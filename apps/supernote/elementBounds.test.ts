import {createElementBounds} from './elementBounds';
import type {PageElement} from './pageSession';

const pageSize = {width: 1404, height: 1872};
// The SDK's digitizer-to-page mapping for this page size.
const {staticBounds, quickBottom, exactBounds} = createElementBounds(
  ({x, y}, {width, height}) => {
    if (width !== 1404) {
      throw new Error('unknown pageSize');
    }
    return {
      x: width - 1 - y / (11864 / (width - 1)),
      y: x / (15819 / (height - 1)),
    };
  },
);

type Points = Array<{x?: number; y?: number}>;

function stroke(points: Points, maxX?: number) {
  const clearCache = jest.fn();
  const element: PageElement = {
    maxX,
    stroke: {
      points: {
        size: async () => points.length,
        getRange: async (start, count) => points.slice(start, start + count),
        clearCache,
      },
    },
  };
  return {element, clearCache};
}

describe('element bounds', () => {
  it('reads stroke points as page pixels', async () => {
    const points = Array.from({length: 1300}, (_, index) => ({
      x: 300 + (index % 200),
      y: 700 + index * 0.1,
    }));
    const {element, clearCache} = stroke([...points, {x: NaN, y: 1}, {}]);

    await expect(exactBounds(element, pageSize)).resolves.toEqual({
      left: 300,
      top: 700,
      right: 499,
      bottom: 700 + 1299 * 0.1,
    });
    expect(clearCache).toHaveBeenCalled();
  });

  it('converts maxX, which is still a digitizer value, down the page', () => {
    // 15819 is the digitizer's far edge, which is the bottom of the page.
    expect(quickBottom({maxX: 15819}, pageSize)).toBeCloseTo(1871);
    expect(quickBottom({maxX: 7000}, pageSize)).toBeCloseTo(827.9, 1);
  });

  it('agrees with itself on where a stroke ends', async () => {
    const {element} = stroke(
      [
        {x: 200, y: 640},
        {x: 420, y: 827.9},
      ],
      7000,
    );
    const {bottom} = await exactBounds(element, pageSize);
    expect(Math.abs(bottom - (quickBottom(element, pageSize) ?? 0))).toBeLessThan(
      1,
    );
  });

  it('has no quick bottom without a usable maxX or page size', () => {
    expect(quickBottom({}, pageSize)).toBeNull();
    expect(quickBottom({maxX: 0}, pageSize)).toBeNull();
    expect(quickBottom({maxX: 7000}, {width: 1000, height: 2000})).toBeNull();
  });

  it('does not mistake digitizer points for page pixels', async () => {
    const {element} = stroke(
      [
        {x: 6000, y: 4000},
        {x: 7000, y: 9000},
      ],
      7000,
    );
    // Everything down to the stroke's lowest edge counts as written on.
    const bounds = await exactBounds(element, pageSize);
    expect(bounds).toMatchObject({left: 0, top: 0, right: 1404});
    expect(bounds.bottom).toBeCloseTo(827.9, 1);
  });

  it('treats an element it cannot describe as filling the page', async () => {
    await expect(exactBounds({}, pageSize)).resolves.toEqual({
      left: 0,
      top: 0,
      right: 1404,
      bottom: 1872,
    });
  });

  it('reads pictures and stars as page pixels', () => {
    expect(
      staticBounds({
        picture: {rect: {left: 100, top: 200, right: 500, bottom: 900}},
      }),
    ).toEqual({left: 100, top: 200, right: 500, bottom: 900});
    expect(
      staticBounds({
        fiveStar: {
          points: [
            {x: 300, y: 400},
            {x: 360, y: 470},
            {x: 240, y: 470},
          ],
        },
      }),
    ).toEqual({left: 240, top: 400, right: 360, bottom: 470});
  });

  it('knows links, headings, text boxes and shapes', () => {
    const box = {X: 10, Y: 20, width: 30, height: 40};
    const expected = {left: 10, top: 20, right: 40, bottom: 60};
    expect(staticBounds({link: box})).toEqual(expected);
    expect(staticBounds({title: box})).toEqual(expected);
    expect(staticBounds({textBox: {textRect: expected}})).toEqual(expected);
    expect(
      staticBounds({
        geometry: {
          points: [
            {x: 10, y: 20},
            {x: 40, y: 20},
          ],
        },
      }),
    ).toEqual({left: 10, top: 20, right: 40, bottom: 21});
    expect(
      staticBounds({
        geometry: {
          points: [],
          ellipseCenterPoint: {x: 100, y: 100},
          ellipseMajorAxisRadius: 30,
          ellipseMinorAxisRadius: 20,
        },
      }),
    ).toEqual({left: 70, top: 70, right: 130, bottom: 130});
  });
});
