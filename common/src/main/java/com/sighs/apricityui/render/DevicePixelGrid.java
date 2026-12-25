package com.sighs.apricityui.render;

/**
 * Document-space to device-pixel-grid snapping, shared by texture-backed elements.
 *
 * <p>Document coordinates are CSS pixels; the sampler reads a texture at whatever sub-pixel
 * offset the geometry lands on. A half-pixel offset makes every texel read halfway between two
 * texels and softens a 1:1 texture exactly like an upscale, so texture quads are snapped to
 * whole device pixels before they are drawn.</p>
 */
public final class DevicePixelGrid {
    /**
     * Snap shared edges once in document space. Rounding the size independently can
     * leave a gap or overlap when adjacent boxes have fractional device-pixel widths.
     */
    public static AABB snap(com.sighs.apricitylayout.api.geometry.Rect box, double scale) {
        float x = snap(box.x(), scale);
        float y = snap(box.y(), scale);
        return new AABB(x, y, snap(box.right(), scale) - x, snap(box.bottom(), scale) - y);
    }

    /**
     * Rounds a document-space coordinate onto the device pixel grid.
     *
     * @param scale device pixels per document pixel (see {@code ApricityViewport.scissorScale()})
     */
    public static float snap(double value, double scale) {
        if (!(scale > 0.0d) || !Double.isFinite(scale)) {
            return (float) value;
        }
        return (float) (Math.round(value * scale) / scale);
    }
}
