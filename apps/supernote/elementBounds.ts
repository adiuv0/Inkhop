import type {PageElement} from './pageSession';
import type {PagePoint, PageRect, PageSize} from './placement';

type LoosePoint = {x?: number; y?: number};

function finiteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

/** Grows `bounds` to cover the points, in page pixels. */
function cover(bounds: PageRect | null, points: LoosePoint[]): PageRect | null {
  let result = bounds;
  for (const {x, y} of points) {
    if (!finiteNumber(x) || !finiteNumber(y)) {
      continue;
    }
    result = result
      ? {
          left: Math.min(result.left, x),
          top: Math.min(result.top, y),
          right: Math.max(result.right, x),
          bottom: Math.max(result.bottom, y),
        }
      : {left: x, top: y, right: x, bottom: y};
  }
  return result;
}

/** A dot or a straight line still takes up room. */
function atLeastOnePixel(bounds: PageRect | null): PageRect | null {
  return (
    bounds && {
      ...bounds,
      right: Math.max(bounds.left + 1, bounds.right),
      bottom: Math.max(bounds.top + 1, bounds.bottom),
    }
  );
}

function boxBounds(box: {
  X?: number;
  Y?: number;
  width?: number;
  height?: number;
}): PageRect | null {
  const {X, Y, width, height} = box;
  return finiteNumber(X) &&
    finiteNumber(Y) &&
    finiteNumber(width) &&
    finiteNumber(height) &&
    width > 0 &&
    height > 0
    ? {left: X, top: Y, right: X + width, bottom: Y + height}
    : null;
}

/** Bounds that are known without reading stroke points, else null. */
export function staticBounds(element: PageElement): PageRect | null {
  const box =
    (element.link && boxBounds(element.link)) ||
    (element.title && boxBounds(element.title));
  if (box) {
    return box;
  }

  const textRect = element.textBox?.textRect;
  if (
    textRect &&
    finiteNumber(textRect.left) &&
    finiteNumber(textRect.top) &&
    finiteNumber(textRect.right) &&
    finiteNumber(textRect.bottom) &&
    textRect.right > textRect.left &&
    textRect.bottom > textRect.top
  ) {
    return {
      left: textRect.left,
      top: textRect.top,
      right: textRect.right,
      bottom: textRect.bottom,
    };
  }

  const picture = element.picture?.rect;
  if (picture) {
    const {left, top, right, bottom} = picture;
    return [left, top, right, bottom].every(finiteNumber)
      ? atLeastOnePixel(
          cover(null, [
            {x: left, y: top},
            {x: right, y: bottom},
          ]),
        )
      : null;
  }

  const shape = cover(null, element.geometry?.points ?? []);
  if (shape) {
    return atLeastOnePixel(shape);
  }

  const ellipse = element.geometry?.ellipseCenterPoint;
  if (ellipse && finiteNumber(ellipse.x) && finiteNumber(ellipse.y)) {
    const radius = Math.max(
      element.geometry?.ellipseMajorAxisRadius ?? 0,
      element.geometry?.ellipseMinorAxisRadius ?? 0,
    );
    return {
      left: ellipse.x - radius,
      top: ellipse.y - radius,
      right: ellipse.x + radius,
      bottom: ellipse.y + radius,
    };
  }

  return atLeastOnePixel(cover(null, element.fiveStar?.points ?? []));
}

/**
 * Where elements lie on the page, in page pixels.
 *
 * Since sn-plugin-lib 0.2 the firmware reports every coordinate in pixels of
 * the saved page, with one exception: `maxX` and `maxY` are still pen digitizer
 * (EMR) values. `emrToPage` converts those.
 */
export function createElementBounds(
  emrToPage: (point: PagePoint, pageSize: PageSize) => PagePoint,
) {
  /**
   * Lowest edge that is known without reading stroke points, else null. The
   * digitizer's X axis runs down the page, so `maxX` is the bottom of a stroke.
   */
  function quickBottom(
    element: PageElement,
    pageSize: PageSize,
  ): number | null {
    const known = staticBounds(element);
    if (known) {
      return known.bottom;
    }
    const {maxX} = element;
    // The SDK's default is zero, which says nothing about where a stroke ends.
    if (!finiteNumber(maxX) || maxX <= 0) {
      return null;
    }
    try {
      const {y} = emrToPage({x: Math.round(maxX), y: 0}, pageSize);
      return finiteNumber(y) ? y : null;
    } catch {
      return null; // A page size this SDK does not know.
    }
  }

  /** Exact bounds. Slow for handwriting. */
  async function exactBounds(
    element: PageElement,
    pageSize: PageSize,
  ): Promise<PageRect> {
    const known = staticBounds(element);
    if (known) {
      return known;
    }

    const strokePoints = element.stroke?.points;
    if (strokePoints) {
      try {
        const count = await strokePoints.size();
        let bounds: PageRect | null = null;
        for (let index = 0; index < count; index += 512) {
          bounds = cover(
            bounds,
            await strokePoints.getRange(index, Math.min(512, count - index)),
          );
        }
        // Points far outside the page are not page pixels. Older firmware
        // reports digitizer values here, which would hide the stroke.
        if (
          bounds &&
          bounds.right <= pageSize.width * 1.1 &&
          bounds.bottom <= pageSize.height * 1.1
        ) {
          return atLeastOnePixel(bounds) as PageRect;
        }
      } catch {
        // Fall through to the conservative element-level boundary below.
      } finally {
        strokePoints.clearCache?.();
      }
    }

    // An element the SDK cannot describe is treated conservatively.
    return {
      left: 0,
      top: 0,
      right: pageSize.width,
      bottom: quickBottom(element, pageSize) ?? pageSize.height,
    };
  }

  return {staticBounds, quickBottom, exactBounds};
}
