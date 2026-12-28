import {
  deliverLink,
  LinkDeliveryError,
  NotInsertedError,
  type DeliveryJournal,
  type PendingDelivery,
} from './delivery';
import {
  createPageSession,
  type PageApi,
  type PageElement,
} from './pageSession';
import type {PageRect} from './placement';
import type {LinkBridgeItem} from './protocol';

const pageSize = {width: 1404, height: 1872};
const file = '/Note/Test.note';

function linkItem(id: string, url = `https://example.com/${id}`) {
  const item: LinkBridgeItem = {
    version: 2,
    id,
    url,
    title: `Title ${id}`,
    createdAt: 1,
  };
  return item;
}

function stroke(num: number, bounds: PageRect): PageElement & {bounds: PageRect} {
  return {uuid: `stroke-${num}`, numInPage: num, maxX: bounds.bottom, bounds};
}

function savedLink(num: number, url: string, uuid: string): PageElement {
  return {
    uuid,
    numInPage: num,
    link: {
      category: 0,
      X: 112,
      Y: 200,
      width: 300,
      height: 48,
      destPath: url,
      linkType: 4,
    },
  };
}

type Options = {
  /** Fails the nth save, counting from one. */
  failSaveAt?: number;
  noElementNums?: boolean;
  /** Scales every quick bottom, as a firmware change to maxX would. */
  quickScale?: number;
  /** Makes the device store a different destination than was asked for. */
  storeUrl?: string;
};

/** A stand-in note page: inserts stay in memory until the note is saved. */
function device(initial: PageElement[], options: Options = {}) {
  const saved: PageElement[] = [...initial];
  let unsaved: PageElement[] = [];
  let nextNum =
    initial.reduce((max, element) => Math.max(max, element.numInPage ?? -1), -1) +
    1;
  const destination = {filePath: file, page: 0};
  const calls = {
    readElements: 0,
    saveNote: 0,
    readElementNums: 0,
    readElement: 0,
    exactBounds: 0,
    insertTextLink: 0,
    selected: [] as PageRect[],
  };
  const linkBounds = (element: PageElement): PageRect | null => {
    const link = element.link;
    if (!link || link.X === undefined || link.Y === undefined) {
      return null;
    }
    return {
      left: link.X,
      top: link.Y,
      right: link.X + (link.width ?? 0),
      bottom: link.Y + (link.height ?? 0),
    };
  };
  const api: PageApi = {
    currentDestination: async () => ({...destination}),
    saveNote: async () => {
      calls.saveNote += 1;
      if (options.failSaveAt === calls.saveNote) {
        throw new Error('Save current note failed.');
      }
      saved.push(...unsaved);
      unsaved = [];
    },
    // The real bridge hands back fresh objects on every read.
    readElements: async () => {
      calls.readElements += 1;
      return saved.map(element => ({...element}));
    },
    readPageSize: async () => pageSize,
    readElementNums: async () => {
      calls.readElementNums += 1;
      return options.noElementNums
        ? null
        : saved.map(element => element.numInPage as number);
    },
    readElement: async (_filePath, _page, num) => {
      calls.readElement += 1;
      const found = saved.find(element => element.numInPage === num);
      return found ? {...found} : null;
    },
    measureLabel: async text => ({label: text, width: 320, height: 48}),
    insertTextLink: async request => {
      calls.insertTextLink += 1;
      unsaved.push({
        uuid: `link-${nextNum}`,
        numInPage: nextNum,
        link: {
          category: 0,
          X: request.rect.left,
          Y: request.rect.top,
          width: request.rect.right - request.rect.left,
          height: request.rect.bottom - request.rect.top,
          destPath: options.storeUrl ?? request.destPath,
          linkType: 4,
        },
      });
      nextNum += 1;
    },
    select: async rect => {
      calls.selected.push(rect);
    },
    staticBounds: element => linkBounds(element),
    quickBottom: element =>
      linkBounds(element)?.bottom ??
      (element.maxX === undefined
        ? null
        : element.maxX * (options.quickScale ?? 1)),
    exactBounds: async element => {
      calls.exactBounds += 1;
      return (
        linkBounds(element) ??
        (element as {bounds?: PageRect}).bounds ?? {
          left: 0,
          top: 0,
          right: pageSize.width,
          bottom: pageSize.height,
        }
      );
    },
  };
  return {api, calls, saved, destination};
}

function harness(initial: PageElement[], options: Options = {}) {
  const page = device(initial, options);
  const session = createPageSession(page.api);
  const journals = new Map<string, DeliveryJournal>();
  const acknowledge = jest.fn(async (_id: string) => true);
  const deliver = (item: LinkBridgeItem) =>
    deliverLink(item, {
      readJournal: async id => journals.get(id) ?? null,
      beginJournal: async (entry: PendingDelivery) => {
        journals.set(entry.id, entry);
        return true;
      },
      completeJournal: async id => {
        journals.set(id, {phase: 'saved', id});
        return true;
      },
      abandonJournal: async id => {
        journals.delete(id);
        return true;
      },
      inspect: session.inspect,
      place: session.place,
      insert: (link, expected) => session.insert(link, expected, () => {}),
      acknowledge,
    });
  return {...page, session, journals, acknowledge, deliver};
}

function linksTo(saved: PageElement[], url: string) {
  return saved.filter(element => element.link?.destPath === url);
}

describe('page session', () => {
  it('reads the page once and reads back only the new link', async () => {
    const h = harness([
      stroke(0, {left: 100, top: 100, right: 900, bottom: 400}),
      stroke(1, {left: 100, top: 420, right: 900, bottom: 600}),
    ]);
    const item = linkItem('a');

    await expect(h.deliver(item)).resolves.toEqual({inserted: true});

    expect(h.calls.readElements).toBe(1);
    expect(h.calls.readElement).toBe(1);
    // One flush before looking at the page, one save after inserting.
    expect(h.calls.saveNote).toBe(2);
    expect(linksTo(h.saved, item.url)).toHaveLength(1);
    expect(h.acknowledge).toHaveBeenCalledWith('a');
    expect(h.session.takeTimings()).toMatchObject({
      baseline: 'page',
      placement: 'below',
      confirm: 'element',
      elements: 2,
    });
  });

  it('places the link under the writing and selects it afterwards', async () => {
    const h = harness([stroke(0, {left: 100, top: 100, right: 900, bottom: 400})]);
    await h.deliver(linkItem('a'));
    const placed = linksTo(h.saved, 'https://example.com/a')[0].link;

    expect(placed?.Y).toBe(418);
    expect(h.calls.selected).toHaveLength(0);
    await h.session.selectLastInserted();
    expect(h.calls.selected).toEqual([
      {left: 104, top: 410, right: 440, bottom: 474},
    ]);
    // Nothing is selected twice.
    await h.session.selectLastInserted();
    expect(h.calls.selected).toHaveLength(1);
  });

  it('keeps the page for further links in the same opening', async () => {
    const h = harness([stroke(0, {left: 100, top: 100, right: 900, bottom: 400})]);

    await h.deliver(linkItem('a'));
    h.session.takeTimings();
    await h.deliver(linkItem('b'));
    await h.deliver(linkItem('c'));

    expect(h.calls.readElements).toBe(1);
    // One flush, then one save per inserted link.
    expect(h.calls.saveNote).toBe(4);
    const tops = ['a', 'b', 'c'].map(
      id => linksTo(h.saved, `https://example.com/${id}`)[0].link?.Y,
    );
    expect(tops).toEqual([418, 484, 550]);
    await h.session.selectLastInserted();
    expect(h.calls.selected).toEqual([
      {left: 104, top: 542, right: 440, bottom: 606},
    ]);
  });

  it('uses a page read made before the link arrived', async () => {
    const h = harness([stroke(0, {left: 100, top: 100, right: 900, bottom: 400})]);

    await h.session.prefetch();
    await expect(h.deliver(linkItem('a'))).resolves.toEqual({inserted: true});

    expect(h.calls.readElements).toBe(1);
    expect(h.calls.saveNote).toBe(2);
    expect(linksTo(h.saved, 'https://example.com/a')[0].link?.Y).toBe(418);
    expect(h.session.takeTimings()).toMatchObject({
      baseline: 'kept',
      confirm: 'element',
    });
  });

  it('lets delivery wait for a page read that is still running', async () => {
    const h = harness([stroke(0, {left: 100, top: 100, right: 900, bottom: 400})]);
    let release: () => void = () => {};
    const gate = new Promise<void>(resolve => {
      release = resolve;
    });
    const readElements = h.api.readElements;
    h.api.readElements = async (filePath, page) => {
      await gate;
      return readElements(filePath, page);
    };

    h.session.prefetch();
    const delivery = h.deliver(linkItem('a'));
    await Promise.resolve();
    release();

    await expect(delivery).resolves.toEqual({inserted: true});
    expect(h.calls.readElements).toBe(1);
    expect(linksTo(h.saved, 'https://example.com/a')).toHaveLength(1);
  });

  it('rereads the page if it changed after the early read', async () => {
    const h = harness([stroke(0, {left: 100, top: 100, right: 900, bottom: 400})]);
    await h.session.prefetch();
    h.saved.push(stroke(50, {left: 100, top: 700, right: 900, bottom: 800}));

    await h.deliver(linkItem('a'));

    expect(h.calls.readElements).toBe(2);
    expect(linksTo(h.saved, 'https://example.com/a')[0].link?.Y).toBe(818);
  });

  it('falls back to the normal read when the early read fails', async () => {
    const h = harness([stroke(0, {left: 100, top: 100, right: 900, bottom: 400})], {
      failSaveAt: 1,
    });

    await expect(h.session.prefetch()).resolves.toBeUndefined();
    await expect(h.deliver(linkItem('a'))).resolves.toEqual({inserted: true});

    expect(h.calls.readElements).toBe(1);
    expect(linksTo(h.saved, 'https://example.com/a')).toHaveLength(1);
  });

  it('rereads the page if it changed between links', async () => {
    const h = harness([stroke(0, {left: 100, top: 100, right: 900, bottom: 400})]);
    await h.deliver(linkItem('a'));
    h.saved.push(stroke(50, {left: 100, top: 700, right: 900, bottom: 800}));

    await h.deliver(linkItem('b'));

    expect(h.calls.readElements).toBe(2);
    expect(linksTo(h.saved, 'https://example.com/b')[0].link?.Y).toBe(818);
  });

  it('falls back to reading the whole page without element numbers', async () => {
    const h = harness(
      [stroke(0, {left: 100, top: 100, right: 900, bottom: 400})],
      {noElementNums: true},
    );

    await expect(h.deliver(linkItem('a'))).resolves.toEqual({inserted: true});

    expect(h.calls.readElement).toBe(0);
    expect(h.calls.readElements).toBe(2);
    expect(h.session.takeTimings()).toMatchObject({confirm: 'page'});
    await h.session.selectLastInserted();
    expect(h.calls.selected).toHaveLength(1);
  });

  it('tells a new link from an existing link to the same address', async () => {
    const item = linkItem('a');
    const h = harness([
      stroke(0, {left: 100, top: 100, right: 900, bottom: 180}),
      savedLink(1, item.url, 'earlier-link'),
    ]);

    await expect(h.deliver(item)).resolves.toEqual({inserted: true});

    expect(linksTo(h.saved, item.url)).toHaveLength(2);
    expect(h.calls.readElements).toBe(1);
  });

  it('does not confirm a link the device stored differently', async () => {
    const h = harness(
      [stroke(0, {left: 100, top: 100, right: 900, bottom: 400})],
      {storeUrl: 'https://example.com/something-else'},
    );

    const failure = await h.deliver(linkItem('a')).catch(error => error);

    expect(failure).toBeInstanceOf(LinkDeliveryError);
    expect((failure as LinkDeliveryError).linkSaved).toBe(false);
    expect((failure as LinkDeliveryError).recoveryPending).toBe(true);
    expect(h.acknowledge).not.toHaveBeenCalled();
    // The cheap check could not match it, so the whole page was read again.
    expect(h.calls.readElements).toBe(2);
  });

  it('does not confirm when the save after inserting fails', async () => {
    const h = harness(
      [stroke(0, {left: 100, top: 100, right: 900, bottom: 400})],
      {failSaveAt: 2},
    );

    const failure = await h.deliver(linkItem('a')).catch(error => error);

    expect(failure).toBeInstanceOf(LinkDeliveryError);
    expect((failure as LinkDeliveryError).linkSaved).toBe(false);
    expect(h.acknowledge).not.toHaveBeenCalled();
    expect(h.journals.get('a')).toMatchObject({phase: 'pending'});
  });

  it('recovers an interrupted delivery from a full read without inserting', async () => {
    const item = linkItem('a');
    const h = harness([
      stroke(0, {left: 100, top: 100, right: 900, bottom: 400}),
      savedLink(1, item.url, 'already-inserted'),
    ]);
    h.journals.set('a', {
      phase: 'pending',
      id: 'a',
      url: item.url,
      filePath: file,
      page: 0,
      linkIds: [],
    });

    await expect(h.deliver(item)).resolves.toEqual({inserted: false});

    expect(h.calls.insertTextLink).toBe(0);
    expect(h.calls.readElements).toBe(1);
    expect(h.calls.saveNote).toBe(1);
    expect(h.acknowledge).toHaveBeenCalledWith('a');
  });

  it('refuses to continue on a different page', async () => {
    const h = harness([stroke(0, {left: 100, top: 100, right: 900, bottom: 400})]);
    const item = linkItem('a');
    const snapshot = await h.session.inspect(item);
    await h.session.place(item, snapshot);
    h.destination.page = 3;

    await expect(
      h.session.insert(item, snapshot, () => {}),
    ).rejects.toBeInstanceOf(NotInsertedError);
    expect(h.calls.insertTextLink).toBe(0);
  });

  it('adds a link to another page after a full page had no room', async () => {
    const wall = stroke(0, {left: 0, top: 0, right: 1404, bottom: 1872});
    const h = harness([wall]);
    const item = linkItem('a');

    await expect(h.deliver(item)).rejects.toThrow('No clear spot');
    expect(h.journals.size).toBe(0);
    expect(h.calls.insertTextLink).toBe(0);

    h.saved.length = 0;
    h.destination.page = 1;
    await expect(h.deliver(item)).resolves.toEqual({inserted: true});
    expect(linksTo(h.saved, item.url)).toHaveLength(1);
  });

  it('measures every stroke when the quick bottoms cannot be believed', async () => {
    // As if maxX were already in pixels and got converted a second time.
    const h = harness(
      [
        stroke(0, {left: 100, top: 100, right: 900, bottom: 400}),
        stroke(1, {left: 100, top: 420, right: 900, bottom: 600}),
      ],
      {quickScale: 0.12},
    );

    await h.deliver(linkItem('a'));

    expect(linksTo(h.saved, 'https://example.com/a')[0].link?.Y).toBe(618);
    expect(h.calls.exactBounds).toBe(2);
    expect(h.session.takeTimings()).toMatchObject({quickBottoms: 'rejected'});
  });

  it('reads few strokes to find a gap on a page written to the bottom', async () => {
    const lines = Array.from({length: 280}, (_, index) =>
      stroke(index, {
        left: 100 + (index % 10) * 120,
        top: 150 + Math.floor(index / 10) * 52,
        right: 100 + (index % 10) * 120 + 100,
        bottom: 150 + Math.floor(index / 10) * 52 + 40,
      }),
    );
    // A short last line near the bottom edge leaves room beside it.
    const lastLine = [
      stroke(300, {left: 100, top: 1650, right: 200, bottom: 1700}),
      stroke(301, {left: 220, top: 1650, right: 320, bottom: 1700}),
    ];
    const h = harness([...lines, ...lastLine]);
    const item = linkItem('a');

    await expect(h.deliver(item)).resolves.toEqual({inserted: true});

    const placed = linksTo(h.saved, item.url)[0].link;
    expect(placed?.X).toBe(332);
    expect(placed?.Y).toBe(1684);
    // Only the two strokes of the last line had to be read exactly. One of them
    // also served to check the quick bottoms.
    expect(h.calls.exactBounds).toBe(2);
    expect(h.session.takeTimings()).toMatchObject({placement: 'gap'});
  });

  it('reads the gap rows early and never reads a stroke twice', async () => {
    const full = () => [
      ...Array.from({length: 280}, (_, index) =>
        stroke(index, {
          left: 100 + (index % 10) * 120,
          top: 150 + Math.floor(index / 10) * 52,
          right: 100 + (index % 10) * 120 + 100,
          bottom: 150 + Math.floor(index / 10) * 52 + 40,
        }),
      ),
      stroke(300, {left: 100, top: 1650, right: 200, bottom: 1700}),
      stroke(301, {left: 220, top: 1650, right: 320, bottom: 1700}),
    ];
    const h = harness(full());
    const item = linkItem('a');

    await h.session.prefetch();
    // Let the warm-up run, as it would while Bluetooth connects.
    for (let tick = 0; tick < 20; tick += 1) {
      await Promise.resolve();
    }
    expect(h.calls.exactBounds).toBe(2);
    await expect(h.deliver(item)).resolves.toEqual({inserted: true});

    // Same spot as without the warm-up, and no extra stroke reads.
    const placed = linksTo(h.saved, item.url)[0].link;
    expect(placed?.X).toBe(332);
    expect(placed?.Y).toBe(1684);
    expect(h.calls.exactBounds).toBe(2);
    expect(h.calls.readElements).toBe(1);
  });

  it('only checks one stroke early when the link fits under the writing', async () => {
    const h = harness([
      stroke(0, {left: 100, top: 100, right: 900, bottom: 400}),
      stroke(1, {left: 100, top: 420, right: 900, bottom: 600}),
    ]);
    await h.session.prefetch();
    for (let tick = 0; tick < 20; tick += 1) {
      await Promise.resolve();
    }
    expect(h.calls.exactBounds).toBe(1);
    await h.deliver(linkItem('a'));
    expect(h.calls.exactBounds).toBe(1);
  });
});
