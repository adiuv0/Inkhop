import {
  addEmrExtremes,
  emptyEmrExtremes,
  emrExtremesToPage,
  estimateLinkSize,
  findOpenPlacement,
  findOpenPlacementNearby,
  getPagePlacementArea,
  pageBottomFromEmrMaxX,
  type LazyObstacle,
  type PageRect,
} from './placement';

const page = {width: 1404, height: 1872};

describe('link placement', () => {
  it('uses EMR X as the handwriting vertical axis', () => {
    const convert = jest.fn(() => ({x: 200, y: 640}));

    expect(pageBottomFromEmrMaxX(4321, page, convert)).toBe(640);
    expect(convert).toHaveBeenCalledWith({x: 4321, y: 0}, page);
  });

  it('reserves approximately the native rendered link height', () => {
    expect(estimateLinkSize('https://example.com', page).height).toBe(48);
  });

  it('uses the preferred clear position', () => {
    const result = findOpenPlacement(
      page,
      estimateLinkSize('https://example.com', page),
      [{left: 100, top: 100, right: 800, bottom: 500}],
      524,
    );

    expect(result?.top).toBe(524);
    expect(result?.left).toBe(getPagePlacementArea(page).left);
  });

  it('finds a real gap when content reaches the bottom of the page', () => {
    const obstacles: PageRect[] = [
      {left: 90, top: 140, right: 1300, bottom: 400},
      {left: 90, top: 600, right: 1300, bottom: 1800},
    ];
    const result = findOpenPlacement(
      page,
      {width: 1000, height: 48},
      obstacles,
      1650,
    );

    expect(result).not.toBeNull();
    expect(result!.top).toBeGreaterThanOrEqual(412);
    expect(result!.bottom).toBeLessThanOrEqual(588);
  });

  it('returns null only when no link-sized opening remains', () => {
    const area = getPagePlacementArea(page);
    const result = findOpenPlacement(
      page,
      {width: area.right - area.left, height: 48},
      [area],
      area.bottom - 48,
    );

    expect(result).toBeNull();
  });
});

describe('lazy link placement', () => {
  const size = {width: 400, height: 48};
  const area = getPagePlacementArea(page);
  const maxTop = area.bottom - size.height;

  function lazy(rect: PageRect, quickBottom: number | null = rect.bottom) {
    const obstacle: LazyObstacle & {reads: number} = {
      quickBottom,
      reads: 0,
      bounds: async () => {
        obstacle.reads += 1;
        return rect;
      },
    };
    return obstacle;
  }

  function clear(result: PageRect, obstacles: PageRect[], padding = 12) {
    return obstacles.every(
      obstacle =>
        result.right <= obstacle.left - padding ||
        result.left >= obstacle.right + padding ||
        result.bottom <= obstacle.top - padding ||
        result.top >= obstacle.bottom + padding,
    );
  }

  it('uses the preferred row without reading writing above it', async () => {
    const above = lazy({left: 100, top: 100, right: 1300, bottom: 500});
    const result = await findOpenPlacementNearby(page, size, [above], 600);

    expect(result).toEqual({
      left: area.left,
      top: 600,
      right: area.left + size.width,
      bottom: 648,
    });
    expect(above.reads).toBe(0);
  });

  it('finds the gap beside the last line of a full page cheaply', async () => {
    // Forty full-width lines of writing, then a short last line at the bottom.
    const lineRects: PageRect[] = Array.from({length: 40}, (_, index) => ({
      left: 100,
      top: 150 + index * 38,
      right: 1300,
      bottom: 150 + index * 38 + 30,
    }));
    const lastRect: PageRect = {left: 100, top: 1680, right: 520, bottom: 1730};
    const lines = lineRects.map(rect => lazy(rect));
    const lastLine = lazy(lastRect);

    const result = await findOpenPlacementNearby(
      page,
      size,
      [...lines, lastLine],
      1748,
    );

    expect(result).not.toBeNull();
    expect(result?.top).toBe(maxTop);
    expect(result?.left).toBe(532);
    expect(clear(result as PageRect, [...lineRects, lastRect])).toBe(true);
    // Only the last line and the line that brushes the same band were read.
    expect(lines.reduce((total, line) => total + line.reads, 0)).toBeLessThan(
      3,
    );
    expect(lastLine.reads).toBe(1);
  });

  it('moves up to the nearest row that has room', async () => {
    const bottomBlock = lazy({left: 90, top: 1500, right: 1320, bottom: 1740});
    const upperBlock = lazy({left: 90, top: 140, right: 1320, bottom: 1300});
    const obstacles = [upperBlock, bottomBlock];

    const result = await findOpenPlacementNearby(page, size, obstacles, 1758);

    expect(result).not.toBeNull();
    const placed = result as PageRect;
    expect(placed.top).toBeGreaterThanOrEqual(1312);
    expect(placed.bottom).toBeLessThanOrEqual(1488);
    expect(placed.left).toBe(area.left);
  });

  it('reads obstacles whose lowest edge is unknown', async () => {
    const unknown = lazy({left: 90, top: 560, right: 1320, bottom: 700}, null);
    const result = await findOpenPlacementNearby(page, size, [unknown], 600);

    expect(unknown.reads).toBe(1);
    expect(result).not.toBeNull();
    expect(
      clear(result as PageRect, [
        {left: 90, top: 560, right: 1320, bottom: 700},
      ]),
    ).toBe(true);
  });

  it('reads each obstacle at most once', async () => {
    const wall = lazy({left: 0, top: 0, right: 1404, bottom: 1872});
    await expect(
      findOpenPlacementNearby(page, size, [wall], 600),
    ).resolves.toBeNull();
    expect(wall.reads).toBe(1);
  });
});

describe('stroke bounds from EMR extremes', () => {
  // The SDK's EMR-to-Android mapping for a 1404 x 1872 portrait page, with
  // the rounding the plugin applies first.
  const emrPage = {width: 1404, height: 1872};
  const toPage = (point: {x: number; y: number}) => {
    const x = Math.round(point.x);
    const y = Math.round(point.y);
    return {
      x: emrPage.width - 1 - y / (11864 / (emrPage.width - 1)),
      y: x / (15819 / (emrPage.height - 1)),
    };
  };

  it('matches converting every point', () => {
    const points = Array.from({length: 300}, (_, index) => ({
      x: 4000 + 3000 * Math.sin(index / 7) + index * 0.37,
      y: 6000 + 2500 * Math.cos(index / 11) - index * 0.21,
    }));
    const extremes = emptyEmrExtremes();
    addEmrExtremes(extremes, points.slice(0, 120));
    addEmrExtremes(extremes, [...points.slice(120), {x: NaN, y: 1}, {}]);
    const converted = points.map(toPage);
    const left = Math.min(...converted.map(point => point.x));
    const top = Math.min(...converted.map(point => point.y));
    expect(emrExtremesToPage(extremes, emrPage, toPage)).toEqual({
      left,
      top,
      right: Math.max(left + 1, ...converted.map(point => point.x)),
      bottom: Math.max(top + 1, ...converted.map(point => point.y)),
    });
  });

  it('has no bounds without points', () => {
    expect(emrExtremesToPage(emptyEmrExtremes(), emrPage, toPage)).toBeNull();
  });
});
