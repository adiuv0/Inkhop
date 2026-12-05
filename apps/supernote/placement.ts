export type PageSize = {
  width: number;
  height: number;
};

export type PageRect = {
  left: number;
  top: number;
  right: number;
  bottom: number;
};

export type LinkSize = {
  width: number;
  height: number;
};

export type PagePoint = {
  x: number;
  y: number;
};

export const LINK_FONT_SIZE = 24;

/**
 * Stroke extrema are stored in EMR pen coordinates. EMR X is the page's
 * vertical axis, so the maximum X must be converted as a point's X value.
 */
export function pageBottomFromEmrMaxX(
  maxX: number,
  pageSize: PageSize,
  toPagePoint: (point: PagePoint, size: PageSize) => PagePoint | null,
): number | null {
  const point = toPagePoint({x: maxX, y: 0}, pageSize);
  return point?.y ?? null;
}

export type EmrExtremes = {
  minX: number;
  minY: number;
  maxX: number;
  maxY: number;
};

export function emptyEmrExtremes(): EmrExtremes {
  return {minX: Infinity, minY: Infinity, maxX: -Infinity, maxY: -Infinity};
}

export function addEmrExtremes(
  extremes: EmrExtremes,
  points: Array<{x?: number; y?: number}>,
): void {
  for (const {x, y} of points) {
    if (
      typeof x === 'number' &&
      typeof y === 'number' &&
      Number.isFinite(x) &&
      Number.isFinite(y)
    ) {
      extremes.minX = Math.min(extremes.minX, x);
      extremes.minY = Math.min(extremes.minY, y);
      extremes.maxX = Math.max(extremes.maxX, x);
      extremes.maxY = Math.max(extremes.maxY, y);
    }
  }
}

/**
 * Page bounds of a stroke from its EMR extremes. The EMR-to-page mapping only
 * scales, swaps and mirrors the axes, so converting two opposite corners gives
 * the same bounds as converting every point, without hundreds of validated
 * conversions per stroke.
 */
export function emrExtremesToPage(
  extremes: EmrExtremes,
  pageSize: PageSize,
  toPagePoint: (point: PagePoint, size: PageSize) => PagePoint | null,
): PageRect | null {
  if (extremes.minX > extremes.maxX || extremes.minY > extremes.maxY) {
    return null;
  }
  const corners = [
    toPagePoint({x: extremes.minX, y: extremes.minY}, pageSize),
    toPagePoint({x: extremes.maxX, y: extremes.maxY}, pageSize),
  ];
  if (corners.some(point => point === null)) {
    return null;
  }
  const [a, b] = corners as PagePoint[];
  const left = Math.min(a.x, b.x);
  const top = Math.min(a.y, b.y);
  return {
    left,
    top,
    right: Math.max(left + 1, a.x, b.x),
    bottom: Math.max(top + 1, a.y, b.y),
  };
}

export function estimateLinkSize(
  url: string,
  pageSize: PageSize,
  fontSize = LINK_FONT_SIZE,
): LinkSize {
  const sideMargin = Math.max(24, Math.round(pageSize.width * 0.08));
  const availableWidth = pageSize.width - sideMargin * 2;
  const estimatedTextWidth = Math.ceil(
    url.length * fontSize * 0.46 + fontSize * 2,
  );

  return {
    width: Math.min(
      availableWidth,
      Math.max(Math.round(pageSize.width * 0.22), estimatedTextWidth),
    ),
    // Native text links at 24 px render at roughly 43 px high on the Nomad.
    // Keep a little breathing room without reserving the old 100+ px band.
    height: Math.ceil(fontSize * 2),
  };
}

export function getPagePlacementArea(pageSize: PageSize): PageRect {
  const sideMargin = Math.max(24, Math.round(pageSize.width * 0.08));
  return {
    left: sideMargin,
    top: Math.max(24, Math.round(pageSize.height * 0.08)),
    right: pageSize.width - sideMargin,
    // Keep clear of the note application's page controls at the bottom.
    bottom:
      pageSize.height - Math.max(72, Math.round(pageSize.height * 0.075)),
  };
}

export function makeRect(
  left: number,
  top: number,
  size: LinkSize,
): PageRect {
  return {
    left,
    top,
    right: left + size.width,
    bottom: top + size.height,
  };
}

function normalizeRect(rect: PageRect): PageRect | null {
  const left = Math.min(rect.left, rect.right);
  const top = Math.min(rect.top, rect.bottom);
  const right = Math.max(rect.left, rect.right);
  const bottom = Math.max(rect.top, rect.bottom);
  if (
    ![left, top, right, bottom].every(Number.isFinite) ||
    right <= left ||
    bottom <= top
  ) {
    return null;
  }
  return {left, top, right, bottom};
}

function intersects(a: PageRect, b: PageRect, padding: number): boolean {
  return !(
    a.right <= b.left - padding ||
    a.left >= b.right + padding ||
    a.bottom <= b.top - padding ||
    a.top >= b.bottom + padding
  );
}

function uniquePositions(values: number[]): number[] {
  return [...new Set(values.filter(Number.isFinite).map(Math.round))];
}

/**
 * Finds a clear link-sized rectangle. Candidates sit on real element edges,
 * so this can use narrow gaps without an expensive pixel-by-pixel scan.
 */
export function findOpenPlacement(
  pageSize: PageSize,
  linkSize: LinkSize,
  rawObstacles: PageRect[],
  preferredTop: number,
  padding = 12,
): PageRect | null {
  const area = getPagePlacementArea(pageSize);
  const width = Math.min(linkSize.width, area.right - area.left);
  const height = linkSize.height;
  const maxLeft = area.right - width;
  const maxTop = area.bottom - height;
  if (maxLeft < area.left || maxTop < area.top) {
    return null;
  }

  const obstacles = rawObstacles
    .map(normalizeRect)
    .filter((rect): rect is PageRect => rect !== null)
    .filter(
      rect =>
        rect.right > area.left &&
        rect.left < area.right &&
        rect.bottom > area.top &&
        rect.top < area.bottom,
    );

  const preferred = Math.max(area.top, Math.min(preferredTop, maxTop));
  const xs = uniquePositions([
    area.left,
    maxLeft,
    ...obstacles.flatMap(rect => [
      rect.right + padding,
      rect.left - width - padding,
    ]),
  ]).filter(left => left >= area.left && left <= maxLeft);
  const ys = uniquePositions([
    preferred,
    area.top,
    maxTop,
    ...obstacles.flatMap(rect => [
      rect.bottom + padding,
      rect.top - height - padding,
    ]),
  ]).filter(top => top >= area.top && top <= maxTop);

  const candidates = ys.flatMap(top =>
    xs.map(left => makeRect(left, top, {width, height})),
  );
  candidates.sort((a, b) => {
    const vertical =
      Math.abs(a.top - preferred) - Math.abs(b.top - preferred);
    if (vertical !== 0) {
      return vertical;
    }
    return a.left - b.left;
  });

  return (
    candidates.find(candidate =>
      obstacles.every(obstacle => !intersects(candidate, obstacle, padding)),
    ) ?? null
  );
}

export type LazyObstacle = {
  /** Lowest edge when it is known without reading stroke points, else null. */
  quickBottom: number | null;
  /** Exact bounds. This can be slow for handwriting, so it is read on demand. */
  bounds(): Promise<PageRect>;
};

/**
 * Finds a clear link-sized rectangle near `preferredTop`, reading exact bounds
 * only for the obstacles that can reach the row being tried.
 *
 * A full page has hundreds of strokes, and reading every stroke's points takes
 * many seconds. Rows are tried nearest first, and a row needs exact bounds
 * only from obstacles whose lowest edge reaches it, so a gap beside the last
 * lines of writing is found after reading a handful of strokes.
 */
export async function findOpenPlacementNearby(
  pageSize: PageSize,
  linkSize: LinkSize,
  obstacles: LazyObstacle[],
  preferredTop: number,
  padding = 12,
  step = 12,
): Promise<PageRect | null> {
  const area = getPagePlacementArea(pageSize);
  const width = Math.min(linkSize.width, area.right - area.left);
  const height = linkSize.height;
  const maxLeft = area.right - width;
  const maxTop = area.bottom - height;
  if (maxLeft < area.left || maxTop < area.top) {
    return null;
  }

  // A stroke's quick bottom ignores pen thickness, so allow for it.
  const quickSlack = 8;
  const exact = new Map<number, PageRect | null>();
  const load = async (index: number) => {
    exact.set(index, normalizeRect(await obstacles[index].bounds()));
  };

  const preferred = Math.round(
    Math.max(area.top, Math.min(preferredTop, maxTop)),
  );
  const tops: number[] = [];
  const reach = Math.max(preferred - area.top, maxTop - preferred);
  for (let distance = 0; distance <= reach + step; distance += step) {
    const below = Math.min(preferred + distance, maxTop);
    const above = Math.max(preferred - distance, area.top);
    if (!tops.includes(below)) {
      tops.push(below);
    }
    if (!tops.includes(above)) {
      tops.push(above);
    }
  }

  for (const top of tops) {
    const bandTop = top - padding;
    const bandBottom = top + height + padding;
    const candidates: number[] = [];
    obstacles.forEach((obstacle, index) => {
      if (
        obstacle.quickBottom === null ||
        obstacle.quickBottom + quickSlack > bandTop
      ) {
        candidates.push(index);
      }
    });
    await Promise.all(
      candidates.filter(index => !exact.has(index)).map(load),
    );
    const blockers = candidates
      .map(index => exact.get(index))
      .filter(
        (rect): rect is PageRect =>
          rect !== null &&
          rect !== undefined &&
          rect.bottom > bandTop &&
          rect.top < bandBottom &&
          rect.right + padding > area.left &&
          rect.left - padding < area.right,
      )
      .sort((a, b) => a.left - b.left);

    let left = area.left;
    let found = false;
    for (const blocker of blockers) {
      if (left + width <= blocker.left - padding) {
        found = true;
        break;
      }
      left = Math.max(left, blocker.right + padding);
    }
    if (found || left <= maxLeft) {
      return makeRect(left, top, {width, height});
    }
  }
  return null;
}
