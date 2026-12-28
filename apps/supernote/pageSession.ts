import {
  NotInsertedError,
  WrongPageError,
  type DeliverySnapshot,
} from './delivery';
import {
  findOpenPlacementNearby,
  getPagePlacementArea,
  LINK_FONT_SIZE,
  makeRect,
  type LinkSize,
  type PageRect,
  type PageSize,
} from './placement';
import {makeLinkLabel, type LinkBridgeItem} from './protocol';

export type PageElement = {
  uuid?: string;
  type?: number;
  pageNum?: number;
  numInPage?: number;
  maxX?: number;
  thickness?: number;
  link?: {
    category?: number;
    X?: number;
    Y?: number;
    width?: number;
    height?: number;
    destPath?: string;
    linkType?: number;
  } | null;
  title?: {X?: number; Y?: number; width?: number; height?: number} | null;
  textBox?: {
    textRect?: {left?: number; top?: number; right?: number; bottom?: number};
  } | null;
  picture?: {
    rect?: {left?: number; top?: number; right?: number; bottom?: number};
  } | null;
  geometry?: {
    points?: Array<{x?: number; y?: number}>;
    ellipseCenterPoint?: {x?: number; y?: number} | null;
    ellipseMajorAxisRadius?: number;
    ellipseMinorAxisRadius?: number;
  } | null;
  fiveStar?: {points?: Array<{x?: number; y?: number}>} | null;
  stroke?: {
    points?: {
      size(): Promise<number>;
      getRange(
        startIndex: number,
        count: number,
      ): Promise<Array<{x?: number; y?: number}>>;
      clearCache?(): void;
    };
  } | null;
};

export type TextLinkRequest = {
  destPath: string;
  destPage: number;
  style: number;
  linkType: number;
  rect: PageRect;
  fontSize: number;
  fullText: string;
  showText: string;
  isItalic: number;
};

/** Everything the page session needs from the device, so it can be tested. */
export type PageApi = {
  currentDestination(): Promise<{filePath: string; page: number}>;
  /** Must reject unless the device confirms that the note was saved. */
  saveNote(): Promise<void>;
  /** Every element on the saved page. Slow on pages with many strokes. */
  readElements(filePath: string, page: number): Promise<PageElement[]>;
  readPageSize(filePath: string, page: number): Promise<PageSize>;
  /** Element numbers on the saved page, or null when they are unavailable. */
  readElementNums(filePath: string, page: number): Promise<number[] | null>;
  /** One element of the saved page by number, or null. */
  readElement(
    filePath: string,
    page: number,
    num: number,
  ): Promise<PageElement | null>;
  measureLabel(
    text: string,
    fontSize: number,
    maxWidth: number,
  ): Promise<{label: string; width: number; height: number}>;
  /** Must reject unless the device accepted the link. */
  insertTextLink(link: TextLinkRequest): Promise<void>;
  /** Lasso-selects whatever lies in the rectangle. */
  select(rect: PageRect): Promise<void>;
  /** Bounds that are known without reading stroke points, else null. */
  staticBounds(element: PageElement, pageSize: PageSize): PageRect | null;
  /** Lowest edge that is known without reading stroke points, else null. */
  quickBottom(element: PageElement, pageSize: PageSize): number | null;
  /** Exact bounds. Slow for handwriting. */
  exactBounds(element: PageElement, pageSize: PageSize): Promise<PageRect>;
};

export type Timings = Record<string, number | string>;

type PageState = {
  filePath: string;
  page: number;
  pageSize: PageSize;
  elements: PageElement[];
  /** Element numbers as the note file reports them, or null if unusable. */
  nums: number[] | null;
  /** Whether quickBottom() can be believed on this page, once checked. */
  quickBottomsAgree?: Promise<boolean>;
};

/** A place chosen for a link, not yet handed to the device. */
type Plan = {
  itemId: string;
  filePath: string;
  page: number;
  linkSize: LinkSize;
  request: TextLinkRequest;
};

/** How far a stroke's quick bottom may be from its exact one, in pixels. */
const QUICK_BOTTOM_TOLERANCE = 8;

function isWebLinkTo(element: PageElement, url: string): boolean {
  return element.link?.linkType === 4 && element.link?.destPath === url;
}

function matchingLinkIds(elements: PageElement[], url: string): string[] {
  const linkIds = elements
    .filter(element => isWebLinkTo(element, url))
    .map(element => {
      if (!element.uuid) {
        throw new Error(
          'This firmware does not expose stable link identifiers. Nothing can be safely confirmed.',
        );
      }
      return element.uuid;
    });
  if (new Set(linkIds).size !== linkIds.length) {
    throw new Error('The page returned ambiguous link identifiers.');
  }
  return linkIds;
}

function uniqueIntegers(values: unknown): number[] | null {
  if (
    !Array.isArray(values) ||
    !values.every(value => Number.isInteger(value)) ||
    new Set(values).size !== values.length
  ) {
    return null;
  }
  return values as number[];
}

/**
 * What one opening of the plugin knows about the destination page.
 *
 * Reading every element takes seconds on a page with hundreds of strokes, so
 * it is done once and kept current as links are added. Every insertion is
 * still saved and read back from the note file before it is confirmed, and
 * anything unexpected falls back to reading the whole page again.
 */
export function createPageSession(api: PageApi) {
  let state: PageState | null = null;
  let planned: Plan | null = null;
  let pending: {itemId: string; rect: PageRect; linkSize: LinkSize} | null =
    null;
  let lastInserted: {rect: PageRect; pageSize: PageSize} | null = null;
  let timings: Timings = {};
  // Shared by the early warm-up and the real search, so no stroke is read twice.
  const exactBounds = new WeakMap<PageElement, Promise<PageRect>>();
  let warmUpStopped = false;
  /** A page read started early; page work waits for it so reads never overlap. */
  let warming: Promise<void> = Promise.resolve();

  async function timed<T>(name: string, work: () => Promise<T>): Promise<T> {
    const started = Date.now();
    try {
      return await work();
    } finally {
      const previous = timings[name];
      timings[name] =
        (typeof previous === 'number' ? previous : 0) + Date.now() - started;
    }
  }

  async function assertDestination(expected: {
    filePath: string;
    page: number;
  }): Promise<void> {
    const current = await api.currentDestination();
    if (
      current.filePath !== expected.filePath ||
      current.page !== expected.page
    ) {
      throw new WrongPageError();
    }
  }

  async function readElementNums(
    filePath: string,
    page: number,
  ): Promise<number[] | null> {
    try {
      return uniqueIntegers(await api.readElementNums(filePath, page));
    } catch {
      return null;
    }
  }

  async function readWholePage(
    filePath: string,
    page: number,
  ): Promise<PageState> {
    const elements = await timed('readPageMs', () =>
      api.readElements(filePath, page),
    );
    const pageSize = await api.readPageSize(filePath, page);
    timings.elements = elements.length;
    return {
      filePath,
      page,
      pageSize,
      elements,
      nums: uniqueIntegers(elements.map(element => element.numInPage)),
    };
  }

  /**
   * Reads back only the element that the insertion added. Returns null
   * whenever that element cannot be singled out exactly.
   */
  async function readInsertedLink(
    current: PageState,
    url: string,
  ): Promise<{element: PageElement; nums: number[]} | null> {
    if (!current.nums) {
      return null;
    }
    const nums = await readElementNums(current.filePath, current.page);
    if (!nums || nums.length !== current.nums.length + 1) {
      return null;
    }
    const before = new Set(current.nums);
    const added = nums.filter(num => !before.has(num));
    if (added.length !== 1) {
      return null;
    }
    let element: PageElement | null;
    try {
      element = await api.readElement(
        current.filePath,
        current.page,
        added[0],
      );
    } catch {
      return null;
    }
    if (!element || !isWebLinkTo(element, url) || !element.uuid) {
      return null;
    }
    if (matchingLinkIds(current.elements, url).includes(element.uuid)) {
      return null;
    }
    return {element, nums};
  }

  function newestLinkBounds(current: PageState, url: string): PageRect | null {
    const newest = current.elements
      .filter(
        element =>
          isWebLinkTo(element, url) && (element.link?.category ?? 0) === 0,
      )
      .sort((a, b) => (b.numInPage ?? -1) - (a.numInPage ?? -1))[0];
    return newest ? api.staticBounds(newest, current.pageSize) : null;
  }

  /**
   * Saves and reads the current page ahead of time, so that the slow read can
   * run while Bluetooth is still connecting. The first inspect() then only
   * checks that nothing was added or removed since. Never rejects: a failed
   * read leaves the normal full read to inspect().
   */
  function prefetch(): Promise<void> {
    warming = timed('prefetchMs', async () => {
      try {
        const {filePath, page} = await api.currentDestination();
        await api.saveNote();
        await assertDestination({filePath, page});
        state = await readWholePage(filePath, page);
      } catch {
        state = null;
      }
    });
    // Not part of `warming`: delivery need not wait for it.
    warming.then(warmUpPlacement).catch(() => undefined);
    return warming;
  }

  /**
   * On a page written to the bottom, starts reading exact stroke bounds for
   * the rows the gap search will try first, while Bluetooth is still busy.
   * It plans for the narrowest link, which every real link is at least as wide
   * as, so the real search needs these rows too. It only fills the cache; the
   * real search still makes every placement decision.
   */
  async function warmUpPlacement(): Promise<void> {
    const current = state;
    if (!current || warmUpStopped) {
      return;
    }
    const {pageSize, elements} = current;
    const area = getPagePlacementArea(pageSize);
    // The height does not depend on the text.
    const {height} = await api.measureLabel(
      'Inkhop',
      LINK_FONT_SIZE,
      area.right - area.left,
    );
    const linkSize = {
      width: Math.min(area.right - area.left, pageSize.width * 0.22),
      height,
    };
    const plan = await planPlacement(current, linkSize);
    if (plan.fitsBelow || warmUpStopped) {
      return;
    }
    await timed('warmUpMs', () =>
      findOpenPlacementNearby(
        pageSize,
        linkSize,
        elements.map((element, index) => ({
          quickBottom: plan.bottoms[index],
          bounds: () =>
            warmUpStopped
              ? Promise.reject(new Error('Warm-up stopped.'))
              : exactElementBounds(element, pageSize),
        })),
        plan.preferredTop,
      ),
    );
  }

  /**
   * The quick bottoms of strokes rest on a value the SDK has deprecated. If the
   * firmware ever reports it differently, links would land on top of writing
   * without any error, so the lowest stroke is measured exactly to check it.
   */
  function quickBottomsAgree(current: PageState): Promise<boolean> {
    const check = async () => {
      let lowest: {element: PageElement; bottom: number} | null = null;
      for (const element of current.elements) {
        const bottom = api.quickBottom(element, current.pageSize);
        if (
          bottom !== null &&
          bottom > (lowest?.bottom ?? -Infinity) &&
          !api.staticBounds(element, current.pageSize)
        ) {
          lowest = {element, bottom};
        }
      }
      if (!lowest) {
        return true;
      }
      const exact = await exactElementBounds(lowest.element, current.pageSize);
      const agree =
        Math.abs(exact.bottom - lowest.bottom) <= QUICK_BOTTOM_TOLERANCE;
      timings.quickBottoms = agree ? 'agree' : 'rejected';
      return agree;
    };
    current.quickBottomsAgree ??= check().catch(() => false);
    return current.quickBottomsAgree;
  }

  /** Where a link of this size goes when the page has room under the writing. */
  async function planPlacement(current: PageState, linkSize: LinkSize) {
    const {pageSize, elements} = current;
    const placementArea = getPagePlacementArea(pageSize);
    const useQuick = await quickBottomsAgree(current);
    const bottoms = await Promise.all(
      elements.map(async element => {
        const quick = useQuick ? api.quickBottom(element, pageSize) : null;
        return (
          quick ?? (await exactElementBounds(element, pageSize)).bottom
        );
      }),
    );
    const occupiedBottom = bottoms.reduce(
      (lowest, bottom) => Math.max(lowest, bottom),
      0,
    );
    const preferredTop = Math.max(placementArea.top, occupiedBottom + 18);
    return {
      bottoms,
      preferredTop,
      fitsBelow: preferredTop + linkSize.height <= placementArea.bottom,
    };
  }

  /** Flushes the editor, verifies the destination, then reads stable link IDs. */
  async function inspect(
    item: LinkBridgeItem,
    expected?: DeliverySnapshot,
  ): Promise<DeliverySnapshot> {
    await warming;
    const {filePath, page} = await api.currentDestination();
    const target = expected ?? {filePath, page, linkIds: []};
    if (filePath !== target.filePath || page !== target.page) {
      throw new WrongPageError();
    }
    const made = pending && pending.itemId === item.id ? pending : null;
    pending = null;
    const current =
      state && state.filePath === filePath && state.page === page
        ? state
        : null;
    let saved = false;

    if (made && current) {
      // The insertion counts only once the note is saved and the new link has
      // been read back from the file.
      await timed('saveMs', api.saveNote);
      saved = true;
      await assertDestination(target);
      const inserted = await timed('confirmMs', () =>
        readInsertedLink(current, item.url),
      );
      if (inserted) {
        const placed = made.rect;
        const element = api.staticBounds(inserted.element, current.pageSize)
          ? inserted.element
          : {
              ...inserted.element,
              link: {
                ...(inserted.element.link ?? {}),
                X: placed.left,
                Y: placed.top,
                width: made.linkSize.width,
                height: made.linkSize.height,
              },
            };
        current.elements.push(element);
        current.nums = inserted.nums;
        lastInserted = {
          rect: api.staticBounds(element, current.pageSize) ?? placed,
          pageSize: current.pageSize,
        };
        timings.confirm = 'element';
        return {
          filePath,
          page,
          linkIds: matchingLinkIds(current.elements, item.url),
        };
      }
      timings.confirm = 'page';
    } else if (!made && !expected && current?.nums) {
      // Another link in the same opening: this page was saved and read moments
      // ago, so it is enough to check that nothing was added or removed.
      const known = current.nums;
      const nums = await timed('checkMs', () =>
        readElementNums(filePath, page),
      );
      if (
        nums &&
        nums.length === known.length &&
        nums.every(num => known.includes(num))
      ) {
        timings.baseline = 'kept';
        return {
          filePath,
          page,
          linkIds: matchingLinkIds(current.elements, item.url),
        };
      }
    }

    // First look at this page, an interrupted delivery, or a result that could
    // not be confirmed cheaply: flush any surviving unsaved insertion and read
    // the durable page in full.
    if (!saved) {
      await timed('saveMs', api.saveNote);
      await assertDestination(target);
    }
    if (!made) {
      timings.baseline = 'page';
    }
    state = await readWholePage(filePath, page);
    if (made) {
      lastInserted = {
        rect: newestLinkBounds(state, item.url) ?? made.rect,
        pageSize: state.pageSize,
      };
    }
    return {
      filePath,
      page,
      linkIds: matchingLinkIds(state.elements, item.url),
    };
  }

  function exactElementBounds(
    element: PageElement,
    pageSize: PageSize,
  ): Promise<PageRect> {
    let bounds = exactBounds.get(element);
    if (!bounds) {
      bounds = api.exactBounds(element, pageSize);
      exactBounds.set(element, bounds);
      // A failed read is retried by whoever asks next.
      bounds.catch(() => exactBounds.delete(element));
    }
    return bounds;
  }

  /** Finds a clear spot for the link. Nothing on the page changes yet. */
  async function place(
    item: LinkBridgeItem,
    expected: DeliverySnapshot,
  ): Promise<void> {
    planned = null;
    await warming;
    await assertDestination(expected);
    if (
      !state ||
      state.filePath !== expected.filePath ||
      state.page !== expected.page
    ) {
      state = await readWholePage(expected.filePath, expected.page);
    }
    const {pageSize, elements} = state;
    const {url} = item;
    const fullLabel = makeLinkLabel(item.title, url, 160);
    const placementArea = getPagePlacementArea(pageSize);
    const measured = await api.measureLabel(
      fullLabel,
      LINK_FONT_SIZE,
      placementArea.right - placementArea.left,
    );
    const linkSize = {
      width: Math.min(
        placementArea.right - placementArea.left,
        Math.max(pageSize.width * 0.22, measured.width),
      ),
      height: measured.height,
    };
    const {bottoms, preferredTop, fitsBelow} = await planPlacement(
      state,
      linkSize,
    );

    let linkRect: PageRect | null = null;
    if (fitsBelow) {
      timings.placement = 'below';
      linkRect = makeRect(placementArea.left, preferredTop, linkSize);
    } else {
      // The page is written to the bottom. Look for the nearest gap, reading
      // exact stroke bounds only where a candidate row needs them. Bounds the
      // early warm-up already read or is reading are reused.
      timings.placement = 'gap';
      try {
        linkRect = await timed('placementMs', () =>
          findOpenPlacementNearby(
            pageSize,
            linkSize,
            elements.map((element, index) => ({
              quickBottom: bottoms[index],
              bounds: () => exactElementBounds(element, pageSize),
            })),
            preferredTop,
          ),
        );
      } finally {
        warmUpStopped = true;
      }
    }
    warmUpStopped = true;

    if (!linkRect) {
      throw new Error(
        'No clear spot on this page is large enough for the link. Turn to another page, then open Inkhop again.',
      );
    }

    planned = {
      itemId: item.id,
      filePath: expected.filePath,
      page: expected.page,
      linkSize,
      request: {
        destPath: url,
        destPage: 0,
        style: 1,
        linkType: 4,
        rect: linkRect,
        fontSize: LINK_FONT_SIZE,
        fullText: fullLabel,
        showText: measured.label,
        isItalic: 0,
      },
    };
  }

  /**
   * Inserts the link where place() put it. It is not confirmed here: the next
   * inspect() saves the note and reads the link back.
   */
  async function insert(
    item: LinkBridgeItem,
    expected: DeliverySnapshot,
    assertActive: () => void,
  ): Promise<void> {
    const plan = planned;
    planned = null;
    try {
      if (
        plan?.itemId !== item.id ||
        plan.filePath !== expected.filePath ||
        plan.page !== expected.page
      ) {
        throw new Error('No spot was chosen for this link.');
      }
      await assertDestination(expected);
      assertActive();
    } catch (error) {
      throw new NotInsertedError(
        error instanceof Error ? error.message : String(error),
      );
    }
    const {request, linkSize} = plan;
    await timed('insertMs', () => api.insertTextLink(request));
    pending = {itemId: item.id, rect: request.rect, linkSize};
  }

  /** Selects the most recently confirmed link so it can be moved straight away. */
  async function selectLastInserted(): Promise<void> {
    const inserted = lastInserted;
    lastInserted = null;
    if (!inserted) {
      return;
    }
    try {
      const {rect, pageSize} = inserted;
      await api.select({
        left: Math.max(0, rect.left - 8),
        top: Math.max(0, rect.top - 8),
        right: Math.min(pageSize.width, rect.right + 8),
        bottom: Math.min(pageSize.height, rect.bottom + 8),
      });
    } catch (error) {
      // The URL is already safely stored. A selection failure must not look
      // like a failed delivery.
      console.warn('Inkhop could not select the inserted link', error);
    }
  }

  /** Durations and choices for the link just handled. Never URLs or titles. */
  function takeTimings(): Timings {
    const taken = timings;
    timings = {};
    return taken;
  }

  return {prefetch, inspect, place, insert, selectLastInserted, takeTimings};
}
