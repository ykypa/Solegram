package org.telegram.ui.Components.blur3.drawable;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.drawable.NinePatchDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;
import androidx.core.math.MathUtils;

import org.telegram.messenger.utils.RadiiUtils;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.Blur3HashImpl;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.LiquidGlassEffect;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProviderThemed;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider;
import org.telegram.ui.Components.blur3.utils.NinePatchBuilder;
import org.telegram.utils.glass.GlassDrawable;
import org.telegram.utils.glass.GlassEngine;
import org.telegram.utils.glass.GlassSettings;
import org.telegram.utils.glass.fade.GlassFadeBlurredDrawable;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.utils.glass.source.GlassSourceWrapped;

import java.lang.ref.WeakReference;
import java.util.Arrays;

/**
 * The glass: a rounded rect of a {@link GlassSource} under a tint, with a shadow and a {@link GlassRim}.
 * <p>
 * How it is drawn depends on the source and changes on the fly, as {@link org.telegram.utils.glass.fade.GlassFadeBlurredDrawable}
 * does it ({@link #resolveImpl}):
 * <ul>
 * <li>an opaque tint or a color source: a nine-patch of the fill and the shadow, baked once per color;</li>
 * <li>a bitmap source: its shader in the shape;</li>
 * <li>a source that keeps track of its drawables ({@link BlurredBackgroundDrawableViewFactory.DrawableOwner}), Android 10+:
 * a render node recorded again when the source tells so, with the liquid glass effect where it is allowed and enabled;</li>
 * <li>anything else, a software canvas, before Android 10: the source drawn into the shape on every draw.</li>
 * </ul>
 * The source is picked by the glass settings out of three: the glass under the liquid glass, the frosted one with the
 * blur only, the static one, without a capture, with no blur. A drawable of one source just has it in all three.
 * <p>
 * The rim is always a nine-patch over the result ({@link GlassRimRenderer}).
 */
public class BlurredBackgroundDrawable extends GlassDrawable implements Theme.Colorable {
    private final GlassSource glassSource;
    private final GlassSource frostedSource;
    private final GlassSource staticSource;
    private GlassSource source;

    public BlurredBackgroundDrawable(@NonNull GlassSource source) {
        this(source, source, source);
    }

    public BlurredBackgroundDrawable(@NonNull GlassSource glassSource, @NonNull GlassSource frostedSource, @NonNull GlassSource staticSource) {
        this.glassSource = glassSource;
        this.frostedSource = frostedSource;
        this.staticSource = staticSource;
        source = pickSource();

        solegramStrokeWidthTop = dpf2(1);
        solegramStrokeWidthBottom = dpf2(2 / 3f);
        boundProps.strokeWidthTop = com.solegram.messenger.SolegramGlass.highlightWidth(solegramStrokeWidthTop, true);
        boundProps.strokeWidthBottom = com.solegram.messenger.SolegramGlass.highlightWidth(solegramStrokeWidthBottom, false);

        shadowLayerRadius = dpf2(1);
        shadowLayerDx = 0;
        shadowLayerDy = dpf2(1 / 3f);
    }

    @Override
    public void getBoundsWithPaddingInset(@NonNull Rect rect) {
        rect.set(boundProps.boundsWithPadding);
    }

    private boolean clipToOutline = true;

    public BlurredBackgroundDrawable setClipToOutline(boolean clipToOutline) {
        this.clipToOutline = clipToOutline;
        if (renderNodeImpl != null) {
            renderNodeImpl.setClipToOutline(clipToOutline);
        }
        return this;
    }

    public BlurredBackgroundDrawable setPadding(int padding) {
        if (boundProps.padding != padding) {
            boundProps.padding = padding;
            boundProps.build();

            onBoundPropsChanged();
        }
        return this;
    }

    public BlurredBackgroundDrawable setHasPadding(boolean hasPadding) {
        boundProps.hasPadding = hasPadding;
        return this;
    }

    @Override
    public boolean getPadding(@NonNull Rect padding) {
        padding.set(boundProps.padding, boundProps.padding, boundProps.padding, boundProps.padding);
        return boundProps.hasPadding;
    }

    public BlurredBackgroundDrawable setRadius(float radius) {
        Arrays.fill(boundProps.radii, radius);
        Arrays.fill(boundProps.shaderRadii, radius);
        boundProps.build();

        onBoundPropsChanged();
        return this;
    }

    public BlurredBackgroundDrawable setRadius(float topLeft, float topRight, float bottomRight, float bottomLeft) {
        boundProps.radii[0] = boundProps.radii[1] = topLeft;
        boundProps.radii[2] = boundProps.radii[3] = topRight;
        boundProps.radii[4] = boundProps.radii[5] = bottomRight;
        boundProps.radii[6] = boundProps.radii[7] = bottomLeft;
        boundProps.build();

        onBoundPropsChanged();
        return this;
    }

    public void setRadius(float topLeft, float topRight, float bottomRight, float bottomLeft, boolean forceBottomZero) {
        boundProps.radii[0] = boundProps.radii[1] = topLeft;
        boundProps.radii[2] = boundProps.radii[3] = topRight;
        boundProps.radii[4] = boundProps.radii[5] = forceBottomZero ? 0 : bottomRight;
        boundProps.radii[6] = boundProps.radii[7] = forceBottomZero ? 0 : bottomLeft;
        boundProps.shaderRadii[0] = boundProps.shaderRadii[1] = topLeft;
        boundProps.shaderRadii[2] = boundProps.shaderRadii[3] = topRight;
        boundProps.shaderRadii[4] = boundProps.shaderRadii[5] = bottomRight;
        boundProps.shaderRadii[6] = boundProps.shaderRadii[7] = bottomLeft;
        boundProps.build();

        onBoundPropsChanged();
    }

    public BlurredBackgroundDrawable setThickness(int thickness) {
        boundProps.liquidThickness = thickness;
        onBoundPropsChanged();
        return this;
    }

    public void setIntensity(float intensity) {
        boundProps.liquidIntensity = intensity;
        onBoundPropsChanged();
    }

    public static final int ARROW_NONE = -1;
    public static final int ARROW_LEFT = 0;
    public static final int ARROW_TOP = 1;
    public static final int ARROW_RIGHT = 2;
    public static final int ARROW_BOTTOM = 3;

    /**
     * An arrow out of a side (a hint): the bounds hold it, the rect is {@code height} smaller on that side. The arrow is a
     * rounded square turned by 45°: its tip is rounded by {@code tipRadius}, it meets the edge with fillets of
     * {@code filletRadius}. {@code position} is where its axis is along the side (x for the top and the bottom), in the
     * coordinates of the bounds; it stays clear of the corners. For the liquid glass, the thickness of the lens should
     * not be over the radius of the tip, nor over the corners', or the lens breaks at their axes.
     */
    public BlurredBackgroundDrawable setArrow(int side, float position, float height, float tipRadius, float filletRadius) {
        final Props p = boundProps;
        if (p.arrowSide != side || p.arrowPosition != position || p.arrowHeight != height || p.arrowTipRadius != tipRadius || p.arrowFilletRadius != filletRadius) {
            p.arrowSide = side;
            p.arrowPosition = position;
            p.arrowHeight = height;
            p.arrowTipRadius = tipRadius;
            p.arrowFilletRadius = filletRadius;
            p.build();

            onBoundPropsChanged();
            invalidateSelf();
        }
        return this;
    }

    public BlurredBackgroundDrawable clearArrow() {
        return setArrow(ARROW_NONE, 0, 0, 0, 0);
    }

    public Rect getPaddedBounds() {
        return boundProps.boundsWithPadding;
    }

    public Path getPath() {
        return boundProps.path;
    }

    @Override
    protected final void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        boundProps.bounds.set(bounds);
        boundProps.build();

        onBoundPropsChanged();
    }

    private void onBoundPropsChanged() {
        solegramCheckAutoLiquid();
        if (renderNodeImpl != null) {
            renderNodeImpl.onBoundPropsChanged();
        }
    }

    @Override
    protected void onSourceOffsetChange(float sourceOffsetX, float sourceOffsetY) {
        if (renderNodeImpl != null) {
            renderNodeImpl.invalidate();
        }
    }

    public GlassSource getSource() {
        return source;
    }

    public GlassSource getUnwrappedSource() {
        return unwrap(source);
    }

    private static GlassSource unwrap(GlassSource source) {
        while (source instanceof GlassSourceWrapped) {
            source = ((GlassSourceWrapped) source).getSource();
        }
        return source;
    }



    /* Colors */

    private BlurredBackgroundColorProvider colorProvider;
    private int shadowColor, backgroundColor, strokeColorTop, strokeColorBottom, outlineShadowColor, outlineColor;
    private float outlineWidth;
    // the drawable's own shadow, back when a theme no longer overrides it
    private float defaultShadowRadius = -1, defaultShadowDx, defaultShadowDy;

    public BlurredBackgroundColorProvider getColorProvider() {
        return colorProvider;
    }

    public BlurredBackgroundDrawable setColorProvider(BlurredBackgroundColorProvider colorProvider) {
        this.colorProvider = colorProvider;
        if (defaultShadowRadius < 0) {
            defaultShadowRadius = shadowLayerRadius;
            defaultShadowDx = shadowLayerDx;
            defaultShadowDy = shadowLayerDy;
        }
        updateColors();

        if (colorProvider instanceof BlurredBackgroundProvider) {
            BlurredBackgroundProvider provider = (BlurredBackgroundProvider) colorProvider;
            setStrokeWidth(provider.getStrokeWidthTop(), provider.getStrokeWidthBottom());
            setShadowParams(provider.getShadowRadius(), provider.getShadowDx(), provider.getShadowDy());
        }
        return this;
    }

    private int outsetX, outsetY;

    public BlurredBackgroundDrawable setOutset(int dx, int dy) {
        this.outsetX = dx;
        this.outsetY = dy;

        return this;
    }

    public int getOutsetX() {
        return outsetX;
    }

    public int getOutsetY() {
        return outsetY;
    }

    private int themeGeneration = org.telegram.ui.ActionBar.ThemeBind.generation();

    /**
     * Called at the start of draw: drawables held in fields and drawn manually (not a view background) are not reached by
     * the theme dispatcher, so they refresh their colors themselves once per theme update.
     */
    private void checkThemeColors() {
        final int generation = org.telegram.ui.ActionBar.ThemeBind.generation();
        if (themeGeneration != generation) {
            themeGeneration = generation;
            try {
                updateColors();
            } catch (Exception e) {
                org.telegram.messenger.FileLog.e(e);
            }
        }
    }

    @Override
    public void updateColors() {
        themeGeneration = org.telegram.ui.ActionBar.ThemeBind.generation();
        if (colorProvider == null) return;
        if (colorProvider instanceof BlurredBackgroundColorProviderThemed) {
            ((BlurredBackgroundColorProviderThemed) colorProvider).updateColors();
        }

        // Solegram: tint, light and shadow follow the glass settings.
        backgroundColor = com.solegram.messenger.SolegramGlass.tint(colorProvider.getBackgroundColor());
        shadowColor = com.solegram.messenger.SolegramGlass.shadow(colorProvider.getShadowColor());
        strokeColorTop = com.solegram.messenger.SolegramGlass.highlight(colorProvider.getStrokeColorTop(), true);
        strokeColorBottom = com.solegram.messenger.SolegramGlass.highlight(colorProvider.getStrokeColorBottom(), false);
        solegramApplyStrokeWidth(); // the outline brightness may have changed
        // the outline and the shadow may follow the theme too (e.g. compact mode's glass)
        outlineShadowColor = colorProvider.getOutlineShadowColor();
        outlineColor = colorProvider.getOutlineColor();
        outlineWidth = colorProvider.getOutlineWidth();
        if (colorProvider instanceof BlurredBackgroundProvider) {
            final BlurredBackgroundProvider provider = (BlurredBackgroundProvider) colorProvider;
            setShadowParams(provider.getShadowRadius(), provider.getShadowDx(), provider.getShadowDy());
        } else if (colorProvider.getShadowRadiusOverride() >= 0) {
            setShadowParams(colorProvider.getShadowRadiusOverride(), 0, colorProvider.getShadowDyOverride());
        } else if (defaultShadowRadius >= 0) {
            setShadowParams(defaultShadowRadius, defaultShadowDx, defaultShadowDy);
        }
        rimFromColors = null;
        if (renderNodeImpl != null) {
            renderNodeImpl.onColorsChanged();
        }
    }



    /* Rim */

    private final GlassRimRenderer rimRenderer = new GlassRimRenderer();
    @Nullable private GlassRim rim;
    @Nullable private GlassRim rimFromColors;
    private float lightAngle = GlassRim.LIGHT_TOP;

    /** A rim of its own (e.g. {@link GlassRim#qrBig()}); null for the crescents and the outline of the color provider. */
    public BlurredBackgroundDrawable setRim(@Nullable GlassRim rim) {
        this.rim = rim;
        invalidateSelf();
        return this;
    }

    /** Where the light of the color provider's rim comes from, see {@link GlassRim#lightAngle}. */
    public BlurredBackgroundDrawable setLightAngle(float lightAngle) {
        if (this.lightAngle != lightAngle) {
            this.lightAngle = lightAngle;
            rimFromColors = null;
            invalidateSelf();
        }
        return this;
    }

    private boolean evenRim;

    /** The stroke colors as an even stroke along the whole edge, not the crescents (a hint: its arrow has no top). */
    public BlurredBackgroundDrawable setEvenRim(boolean evenRim) {
        if (this.evenRim != evenRim) {
            this.evenRim = evenRim;
            rimFromColors = null;
            invalidateSelf();
        }
        return this;
    }

    private GlassRim getRim() {
        if (rim != null) {
            return rim;
        }
        if (rimFromColors == null) {
            rimFromColors = evenRim
                ? GlassRim.evenOf(
                    boundProps.strokeWidthTop, strokeColorTop,
                    boundProps.strokeWidthBottom, strokeColorBottom,
                    outlineWidth, outlineColor)
                : GlassRim.of(lightAngle,
                    boundProps.strokeWidthTop, strokeColorTop,
                    boundProps.strokeWidthBottom, strokeColorBottom,
                    outlineWidth, outlineColor);
        }
        return rimFromColors;
    }

    private void drawRim(Canvas canvas, float alpha) {
        if (solegramStrokeHidden) {
            return; // Solegram: something else draws the outline over it (the liquid menu's rim)
        }
        final Rect r = boundProps.boundsWithPadding;
        if (boundProps.hasCustom) {
            solegramDrawPathLight(canvas, r, alpha);
            final int top = Theme.multAlpha(strokeColorTop, alpha), bottom = Theme.multAlpha(strokeColorBottom, alpha);
            final float band = r.height(); // as the plain pill: both strokes run the whole outline, the top one fading down
            if (Color.alpha(top) != 0) {
                solegramPaintStrokeTop.setColor(top);
                solegramPaintStrokeTop.setStrokeWidth(boundProps.strokeWidthTop);
                solegramDrawShapeStroke(canvas, r, boundProps.strokeWidthTop, true, solegramPaintStrokeTop, band);
            }
            if (Color.alpha(bottom) != 0) {
                solegramPaintStrokeBottom.setColor(bottom);
                solegramPaintStrokeBottom.setStrokeWidth(boundProps.strokeWidthBottom);
                solegramDrawShapeStroke(canvas, r, boundProps.strokeWidthBottom, false, solegramPaintStrokeBottom, band);
            }
            return;
        }
        if (boundProps.squircle) {
            final int top = Theme.multAlpha(strokeColorTop, alpha), bottom = Theme.multAlpha(strokeColorBottom, alpha);
            if (Color.alpha(top) != 0) {
                solegramPaintStrokeTop.setColor(top);
                solegramPaintStrokeTop.setStrokeWidth(boundProps.strokeWidthTop);
                solegramDrawShapeStroke(canvas, r, boundProps.strokeWidthTop, true, solegramPaintStrokeTop);
            }
            if (Color.alpha(bottom) != 0) {
                solegramPaintStrokeBottom.setColor(bottom);
                solegramPaintStrokeBottom.setStrokeWidth(boundProps.strokeWidthBottom);
                solegramDrawShapeStroke(canvas, r, boundProps.strokeWidthBottom, false, solegramPaintStrokeBottom);
            }
            return;
        }
        if (!boundProps.hasArrow()) {
            // Solegram: the outline drawn along the shape, as before 13.2 (Telegram's baked rim is stretched from a
            // small mask and came out jagged and uneven)
            final int top = Theme.multAlpha(strokeColorTop, alpha), bottom = Theme.multAlpha(strokeColorBottom, alpha);
            if (Color.alpha(top) != 0) {
                solegramPaintStrokeTop.setColor(top);
                solegramPaintStrokeTop.setStrokeWidth(boundProps.strokeWidthTop);
                drawStroke(canvas, r.left, r.top, r.right, r.bottom, boundProps.radii, boundProps.strokeWidthTop, true, solegramPaintStrokeTop);
            }
            if (Color.alpha(bottom) != 0) {
                solegramPaintStrokeBottom.setColor(bottom);
                solegramPaintStrokeBottom.setStrokeWidth(boundProps.strokeWidthBottom);
                drawStroke(canvas, r.left, r.top, r.right, r.bottom, boundProps.radii, boundProps.strokeWidthBottom, false, solegramPaintStrokeBottom);
            }
            return;
        }
        if (boundProps.hasArrow()) {
            rimRenderer.drawPath(canvas, boundProps.path, boundProps.shapeKey, r.left, r.top, r.right, r.bottom, getRim(), alpha);
        } else {
            rimRenderer.draw(canvas, r.left, r.top, r.right, r.bottom, boundProps.radii, getRim(), alpha);
        }
    }



    /* Bound Props */

    private final Props boundProps = new Props();

    private static class Props {
        final Rect bounds = new Rect();
        final float[] radii = new float[8];
        final float[] shaderRadii = new float[8];
        int padding;
        boolean hasPadding;

        int liquidThickness;
        float liquidIntensity = 0.75f;
        float liquidIndex = 1.5f;

        float strokeWidthTop;
        float strokeWidthBottom;

        final Path path = new Path();
        boolean radiiAreSame = true;
        // Solegram: the iOS-like shape (SolegramSquircle) of floating glass rounded at every corner
        boolean squircle;
        boolean squircleAllowed = true;
        boolean squircleSetting;
        final com.solegram.messenger.ui.SolegramSquircle.Shape squircleShape = new com.solegram.messenger.ui.SolegramSquircle.Shape();
        final Rect boundsWithPadding = new Rect();

        int arrowSide = ARROW_NONE;
        float arrowPosition, arrowHeight, arrowTipRadius, arrowFilletRadius;
        /** The rect without the arrow. */
        final RectF body = new RectF();
        /** The arrow along its side, from the side's start (see {@link #buildArrowPath}); half its width at the edge. */
        float arrowAxis, arrowHalfBase;
        /** The space along the side from the arrow to the corners. */
        float arrowFreeStart, arrowFreeEnd;
        /** What the shape with the arrow depends on, for the baked rim. */
        long shapeKey;
        private final Matrix arrowMatrix = new Matrix();
        private final RectF arrowOval = new RectF();
        private final float[] arrowRadii = new float[4];

        boolean hasArrow() {
            return arrowSide != ARROW_NONE && arrowHeight > 0;
        }

        /** Solegram: an outline given from outside (e.g. the chat title pill hugging the avatar's shape). */
        final Path custom = new Path();
        boolean hasCustom;

        /** Any outline that is not a plain / squircle rounded rect: drawn and clipped as a path. */
        boolean shaped() {
            return hasArrow() || hasCustom;
        }

        void build() {
            radiiAreSame = RadiiUtils.radiiAreSame(radii);

            boundsWithPadding.set(bounds);
            boundsWithPadding.inset(padding, padding);
            body.set(boundsWithPadding);

            path.rewind();
            squircleSetting = com.solegram.messenger.ui.SolegramSquircle.enabled();
            final int sw = boundsWithPadding.width(), sh = boundsWithPadding.height();
            // round buttons stay circles, as on iOS
            final boolean circle = Math.abs(sw - sh) <= Math.max(sw, sh) * 0.1f && radii[0] >= Math.min(sw, sh) / 2f - 1;
            squircle = squircleSetting && squircleAllowed && !shaped() && radiiAreSame && radii[0] >= dp(6)
                && sw > 0 && sh > 0 && !circle;
            if (hasCustom) {
                path.set(custom);
            } else if (hasArrow()) {
                buildArrowPath();
            } else if (squircle) {
                com.solegram.messenger.ui.SolegramSquircle.addTo(path,
                    boundsWithPadding.left, boundsWithPadding.top, boundsWithPadding.right, boundsWithPadding.bottom,
                    radii[0], squircleShape);
            } else {
                path.addRoundRect(
                    boundsWithPadding.left,
                    boundsWithPadding.top,
                    boundsWithPadding.right,
                    boundsWithPadding.bottom,
                    radii, Path.Direction.CW);
            }
            path.close();
        }

        /**
         * The rect with the arrow, built with its side on top (the side along x, the arrow up) and turned into place.
         * The geometry is the shader's one (liquid_glass_shader.agsl, sdArrowEdge).
         */
        private void buildArrowPath() {
            final boolean vertical = arrowSide == ARROW_LEFT || arrowSide == ARROW_RIGHT;
            switch (arrowSide) {
                case ARROW_LEFT: body.left += arrowHeight; break;
                case ARROW_TOP: body.top += arrowHeight; break;
                case ARROW_RIGHT: body.right -= arrowHeight; break;
                default: body.bottom -= arrowHeight; break;
            }
            final float w = vertical ? body.height() : body.width();
            final float h = vertical ? body.width() : body.height();
            // the corners as they are with the side on top: top-left, top-right, bottom-right, bottom-left
            final int first;
            switch (arrowSide) {
                case ARROW_LEFT: first = 3; break;
                case ARROW_TOP: first = 0; break;
                case ARROW_RIGHT: first = 1; break;
                default: first = 2; break;
            }
            final float maxRadius = Math.max(0, Math.min(w, h) / 2f);
            for (int i = 0; i < 4; i++) {
                arrowRadii[i] = Math.min(radii[((first + i) % 4) * 2], maxRadius);
            }
            final float rTL = arrowRadii[0], rTR = arrowRadii[1], rBR = arrowRadii[2], rBL = arrowRadii[3];
            final float ah = arrowHeight;
            final float rt = Math.min(arrowTipRadius, ah);
            final float rf = arrowFilletRadius;
            final float S = (float) Math.sqrt(0.5);
            final float SQ2m1 = (float) Math.sqrt(2) - 1;
            arrowHalfBase = ah + (rt + rf) * SQ2m1;

            float ax;
            switch (arrowSide) {
                case ARROW_LEFT: ax = body.bottom - arrowPosition; break;
                case ARROW_TOP: ax = arrowPosition - body.left; break;
                case ARROW_RIGHT: ax = arrowPosition - body.top; break;
                default: ax = body.right - arrowPosition; break;
            }
            final float minAx = rTL + arrowHalfBase, maxAx = w - rTR - arrowHalfBase;
            ax = minAx <= maxAx ? MathUtils.clamp(ax, minAx, maxAx) : w / 2f;
            arrowAxis = ax;
            arrowFreeStart = ax - rTL;
            arrowFreeEnd = w - rTR - ax;

            path.moveTo(rTL, 0);
            // the fillet, the side up to the tip, the tip, the side down, the fillet
            final float cf = arrowHalfBase;
            arrowOval.set(ax - cf - rf, -2 * rf, ax - cf + rf, 0);
            path.arcTo(arrowOval, 90, -45, false);
            arrowOval.set(ax - rt, -ah, ax + rt, -ah + 2 * rt);
            path.arcTo(arrowOval, 225, 90, false);
            arrowOval.set(ax + cf - rf, -2 * rf, ax + cf + rf, 0);
            path.arcTo(arrowOval, 135, -45, false);
            corner(w - rTR * 2, 0, rTR, 270);
            corner(w - rBR * 2, h - rBR * 2, rBR, 0);
            corner(0, h - rBL * 2, rBL, 90);
            corner(0, 0, rTL, 180);

            switch (arrowSide) {
                case ARROW_LEFT: arrowMatrix.setRotate(-90); arrowMatrix.postTranslate(body.left, body.bottom); break;
                case ARROW_TOP: arrowMatrix.setTranslate(body.left, body.top); break;
                case ARROW_RIGHT: arrowMatrix.setRotate(90); arrowMatrix.postTranslate(body.right, body.top); break;
                default: arrowMatrix.setRotate(180); arrowMatrix.postTranslate(body.right, body.bottom); break;
            }
            path.transform(arrowMatrix);

            long k = 0xcbf29ce484222325L;
            k = mix(k, arrowSide);
            k = mix(k, Math.round(w * 4));
            k = mix(k, Math.round(h * 4));
            k = mix(k, Math.round(ax * 4));
            k = mix(k, Math.round(ah * 4));
            k = mix(k, Math.round(rt * 4));
            k = mix(k, Math.round(rf * 4));
            for (float r : arrowRadii) {
                k = mix(k, Math.round(r * 4));
            }
            // the subpixel position of the body in the bounds
            k = mix(k, Math.round((body.left - boundsWithPadding.left) * 4));
            k = mix(k, Math.round((body.top - boundsWithPadding.top) * 4));
            shapeKey = k;
        }

        private void corner(float left, float top, float r, float startAngle) {
            if (r <= 0) {
                // a sharp corner is the corner of its oval
                path.lineTo(left, top);
                return;
            }
            arrowOval.set(left, top, left + r * 2, top + r * 2);
            path.arcTo(arrowOval, startAngle, 90, false);
        }

        private static long mix(long k, int v) {
            k ^= v;
            return k * 0x100000001b3L;
        }

        /** The direction out of the body on the arrow's side, x and y. */
        float arrowDirX() {
            return arrowSide == ARROW_LEFT ? -1 : arrowSide == ARROW_RIGHT ? 1 : 0;
        }

        float arrowDirY() {
            return arrowSide == ARROW_TOP ? -1 : arrowSide == ARROW_BOTTOM ? 1 : 0;
        }

        /** The point of the edge on the arrow's axis, in the coordinates of the bounds. */
        float arrowAxisX() {
            switch (arrowSide) {
                case ARROW_LEFT: return body.left;
                case ARROW_RIGHT: return body.right;
                case ARROW_TOP: return body.left + arrowAxis;
                default: return body.right - arrowAxis;
            }
        }

        float arrowAxisY() {
            switch (arrowSide) {
                case ARROW_TOP: return body.top;
                case ARROW_BOTTOM: return body.bottom;
                case ARROW_RIGHT: return body.top + arrowAxis;
                default: return body.bottom - arrowAxis;
            }
        }

        void drawShadows(Canvas canvas, Paint paint, boolean useInAppKeyboardOptimization) {
            if (useInAppKeyboardOptimization && !shaped() && !squircle) {
                final float bottom = MathUtils.clamp(boundsWithPadding.top + radii[0] * 2,
                        boundsWithPadding.top, boundsWithPadding.bottom);

                canvas.save();
                canvas.clipRect(bounds.left, bounds.top, bounds.right, bottom);
                canvas.drawRoundRect(boundsWithPadding.left, boundsWithPadding.top,
                        boundsWithPadding.right, bottom, radii[0], radii[0], paint);
                canvas.restore();
            } else {
                draw(canvas, paint);
            }
        }

        void draw(Canvas canvas, Paint paint) {
            if (radiiAreSame && !shaped() && !squircle) {
                canvas.drawRoundRect(
                    boundsWithPadding.left,
                    boundsWithPadding.top,
                    boundsWithPadding.right,
                    boundsWithPadding.bottom,
                    radii[0], radii[0], paint);
            } else {
                canvas.drawPath(path, paint);
            }
        }
    }



    /* Outline */

    private ViewOutlineProvider viewOutlineProvider;

    public ViewOutlineProvider getViewOutlineProvider() {
        if (viewOutlineProvider == null) {
            viewOutlineProvider = new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    BlurredBackgroundDrawable.this.getOutline(outline);
                }
            };
        }
        return viewOutlineProvider;
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        if (boundProps.shaped()) {
            // a path with the fillets is not convex: before Android 11 the outline is the rect alone
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                outline.setPath(boundProps.path);
            } else {
                final RectF body = boundProps.body;
                outline.setRoundRect((int) body.left, (int) body.top, (int) body.right, (int) body.bottom, boundProps.radii[0]);
            }
            return;
        }
        if (boundProps.squircle && Build.VERSION.SDK_INT >= 33) {
            // Solegram: since Android 13 any outline clips, so the views clip to the glass's own shape
            outline.setPath(boundProps.path);
            return;
        }
        BlurredBackgroundDrawable.getOutline(outline, boundProps.boundsWithPadding, boundProps.radii);
    }

    private static Path tmpPath = new Path();
    private static void getOutline(Outline outline, Rect rect, float[] radii) {
        final boolean radiiAreSame = RadiiUtils.radiiAreSame(radii);
        if (radiiAreSame) {
            outline.setRoundRect(rect, Math.min(radii[0], Math.min(rect.width(), rect.height()) / 2f));
        } else {
            if (tmpPath == null) {
                tmpPath = new Path();
            } else {
                tmpPath.rewind();
            }
            tmpPath.addRoundRect(
                rect.left, rect.top,
                rect.right, rect.bottom,
                radii, Path.Direction.CW
            );
            outline.setConvexPath(tmpPath);
        }
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {

    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }



    /* Shadow and stroke params */

    private boolean inAppKeyboardOptimization;

    public void enableInAppKeyboardOptimization() {
        inAppKeyboardOptimization = true;
        if (boundProps.squircleAllowed) {
            // a panel of the keyboard: it keeps its plain shape
            boundProps.squircleAllowed = false;
            boundProps.build();
            onBoundPropsChanged();
        }
    }

    /**
     * Solegram: the iOS-like squircle ends are narrower than a round end, so glass that holds an avatar at its end (the
     * chat header pills) keeps the plain rounded rect, concentric with the avatar — else the avatar pokes out of it.
     */
    public void solegramSetSquircleAllowed(boolean allowed) {
        if (inAppKeyboardOptimization || boundProps.squircleAllowed == allowed) {
            return;
        }
        boundProps.squircleAllowed = allowed;
        boundProps.build();
        onBoundPropsChanged();
    }

    private float shadowLayerRadius;
    private float shadowLayerDx;
    private float shadowLayerDy;
    private float shadowAlpha = 1.0f;

    public void setShadowParams(float radius, float dx, float dy) {
        shadowLayerRadius = radius;
        shadowLayerDx = dx;
        shadowLayerDy = dy;
    }

    public void setShadowAlpha(float alpha) {
        shadowAlpha = alpha;
    }

    public void setStrokeWidth(float strokeWidthTop, float strokeWidthBottom) {
        solegramStrokeWidthTop = strokeWidthTop;
        solegramStrokeWidthBottom = strokeWidthBottom;
        boundProps.strokeWidthTop = com.solegram.messenger.SolegramGlass.highlightWidth(strokeWidthTop, true);
        boundProps.strokeWidthBottom = com.solegram.messenger.SolegramGlass.highlightWidth(strokeWidthBottom, false);
        rimFromColors = null;
    }

    // region Solegram

    private final Paint solegramPaintStrokeTop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint solegramPaintStrokeBottom = new Paint(Paint.ANTI_ALIAS_FLAG);
    {
        solegramPaintStrokeTop.setStyle(Paint.Style.STROKE);
        solegramPaintStrokeBottom.setStyle(Paint.Style.STROKE);
    }

    /**
     * Solegram: the glass takes this outline (in the drawable's own coordinates, like its bounds) instead of its rounded
     * rect — blur, tint, shadow, light edge and clip all follow it; null gives the rounded rect back.
     */
    public void solegramSetShape(@Nullable Path shape) {
        if (shape == null) {
            if (!boundProps.hasCustom) {
                return;
            }
            boundProps.hasCustom = false;
            boundProps.custom.rewind();
        } else {
            boundProps.custom.set(shape);
            boundProps.hasCustom = true;
        }
        boundProps.build();
        onBoundPropsChanged();
        invalidateSelf();
    }

    public boolean solegramHasShape() {
        return boundProps.hasCustom;
    }

    private Paint solegramLightPaint;
    private android.graphics.LinearGradient solegramLightShader;
    private final Matrix solegramLightMatrix = new Matrix();

    /**
     * With a custom outline the liquid shader's light on the edge (it follows its rounded rect) is off; this draws the
     * same light along the real outline: a crisp line just inside it, brightest where it faces the top left, then the
     * bottom right, faint on the flanks — as the shader's formula (lineK = 0.2 + 0.55·strength).
     */
    private void solegramDrawPathLight(Canvas canvas, Rect r, float alpha) {
        // only where the shader would have drawn its light: the render node with the liquid lens on a hardware canvas
        // (a software capture draws without the shader), a tint that lets the picture through, no arrow
        if (Build.VERSION.SDK_INT < 33 || renderNodeImpl == null || resolveImpl() != renderNodeImpl || !canvas.isHardwareAccelerated()
            || boundProps.hasArrow() || Color.alpha(backgroundColor) == 255) {
            return;
        }
        final ImplRenderNode node = (ImplRenderNode) renderNodeImpl;
        if (node.liquidGlassEffect == null || !node.liquidGlassEffect.isExtended()) {
            return;
        }
        final float rim = com.solegram.messenger.SolegramGlass.rim();
        if (rim <= 0 || alpha <= 0) {
            return;
        }
        if (solegramLightPaint == null) {
            solegramLightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            solegramLightPaint.setStyle(Paint.Style.STROKE);
            solegramLightPaint.setStrokeJoin(Paint.Join.ROUND);
            // the shader's light from the top left on a wide pill: the top side 0.65, the bottom 0.46 (0.65 · 0.7)
            solegramLightShader = new android.graphics.LinearGradient(0, 0, 0, 1,
                new int[]{0xA6FFFFFF, 0x80FFFFFF, 0x75FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            solegramLightPaint.setShader(solegramLightShader);
        }
        final float strength = Math.min(1f, rim / 0.35f);
        final float lineK = 0.2f + 0.55f * strength;
        solegramLightMatrix.setScale(1, Math.max(1, r.height()));
        solegramLightMatrix.postTranslate(0, r.top);
        solegramLightShader.setLocalMatrix(solegramLightMatrix);
        // in the shader the light is under the tint layer: it shows through by (1 − tint)
        final float through = 1f - Color.alpha(backgroundColor) / 255f;
        solegramLightPaint.setAlpha((int) (255 * Math.min(1f, lineK) * through * alpha));
        // the shader's line: full for ~0.8 px, gone by ~2.8 px inside the edge (screen pixels)
        solegramLightPaint.setStrokeWidth(2 * 1.8f);
        canvas.save();
        canvas.clipPath(boundProps.path);
        canvas.drawPath(boundProps.path, solegramLightPaint);
        canvas.restore();
    }

    private final Path solegramStrokePath = new Path();
    private final Matrix solegramStrokeMatrix = new Matrix();

    /**
     * The outline of the iOS-like shape, drawn as {@link #drawStroke} draws it for a rounded rect: the shape a bit
     * wider and moved in by half the stroke, so the line lies just inside the edge and thins out down the sides.
     */
    private void solegramDrawShapeStroke(Canvas canvas, Rect r, float strokeWidth, boolean isTop, Paint paint) {
        solegramDrawShapeStroke(canvas, r, strokeWidth, isTop, paint, boundProps.radii[0] * 2);
    }

    private void solegramDrawShapeStroke(Canvas canvas, Rect r, float strokeWidth, boolean isTop, Paint paint, float band) {
        final float w = r.width();
        if (w <= 0 || strokeWidth <= 0) {
            return;
        }
        final float half = strokeWidth / 2f;
        solegramStrokeMatrix.setScale((w + 2 * half) / w, 1f, r.exactCenterX(), 0);
        solegramStrokeMatrix.postTranslate(0, isTop ? half : -half);
        boundProps.path.transform(solegramStrokeMatrix, solegramStrokePath);
        canvas.save();
        final boolean visible = isTop
            ? canvas.clipRect(r.left - half, r.top, r.right + half, MathUtils.clamp(r.top + band, r.top, r.bottom))
            : canvas.clipRect(r.left - half, MathUtils.clamp(r.bottom - band, r.top, r.bottom), r.right + half, r.bottom);
        if (visible) {
            canvas.drawPath(solegramStrokePath, paint);
        }
        canvas.restore();
    }

    // the outline as Solegram drew it before Telegram 13.2: a stroke along the top and one along the bottom
    public static void drawStroke(
        Canvas canvas,
        float left, float top, float right, float bottom,
        float[] radii, float strokeWidth, boolean isTop,
        Paint paint
    ) {

        final boolean radiiAreSame = isTop ?
            radii[0] == radii[1] && radii[1] == radii[2] && radii[2] == radii[3]:
            radii[4] == radii[5] && radii[5] == radii[6] && radii[6] == radii[7];

        final float strokeHalf = strokeWidth / 2f;

        if (isTop) {
            // float topLeft, float topRight, float bottomRight, float bottomLeft

            if (radiiAreSame) {
                canvas.save();
                if (canvas.clipRect(left, top, right, MathUtils.clamp(top + radii[0] * 2, top, bottom))) {
                    canvas.drawRoundRect(
                            left - strokeHalf,
                            top + strokeHalf,
                            right + strokeHalf,
                            bottom + strokeHalf,
                            radii[0], radii[0],
                            paint
                    );
                }
                canvas.restore();
            } else {
                // Solegram: each half down to its own corner (at least to the middle, for the straight side of a small
                // corner): with one height for both, a round end beside a small corner lost most of its outline
                final float cx = (left + right) / 2f;
                final float half = (bottom - top) / 2f;
                canvas.save();
                if (canvas.clipRect(left, top, cx, MathUtils.clamp(top + Math.max(radii[1] * 2, half), top, bottom))) {
                    canvas.drawRoundRect(
                            left - strokeHalf,
                            top + strokeHalf,
                            right + strokeHalf,
                            bottom + strokeHalf,
                            radii[0], radii[1],
                            paint
                    );
                }
                canvas.restore();
                canvas.save();
                if (canvas.clipRect(cx, top, right, MathUtils.clamp(top + Math.max(radii[3] * 2, half), top, bottom))) {
                    canvas.drawRoundRect(
                            left - strokeHalf,
                            top + strokeHalf,
                            right + strokeHalf,
                            bottom + strokeHalf,
                            radii[2], radii[3],
                            paint
                    );
                }
                canvas.restore();
            }
        } else {
            if (radiiAreSame) {
                canvas.save();
                if (canvas.clipRect(left, MathUtils.clamp(bottom - radii[4] * 2, top, bottom), right, bottom)) {
                    canvas.drawRoundRect(
                            left - strokeHalf,
                            top - strokeHalf,
                            right + strokeHalf,
                            bottom - strokeHalf,
                            radii[4], radii[4],
                            paint
                    );
                }
                canvas.restore();
            } else {
                final float cx = (left + right) / 2f;
                final float half = (bottom - top) / 2f;
                canvas.save();
                if (canvas.clipRect(left, MathUtils.clamp(bottom - Math.max(radii[7] * 2, half), top, bottom), cx, bottom)) {
                    canvas.drawRoundRect(
                            left - strokeHalf,
                            top - strokeHalf,
                            right + strokeHalf,
                            bottom - strokeHalf,
                            radii[6], radii[7],
                            paint
                    );
                }
                canvas.restore();
                canvas.save();
                if (canvas.clipRect(cx, MathUtils.clamp(bottom - Math.max(radii[5] * 2, half), top, bottom), right, bottom)) {
                    canvas.drawRoundRect(
                            left - strokeHalf,
                            top - strokeHalf,
                            right + strokeHalf,
                            bottom - strokeHalf,
                            radii[4], radii[5],
                            paint
                    );
                }
                canvas.restore();
            }
        }
    }

    public static void drawStroke(Canvas canvas, RectF rect,
                                     float radii, float strokeWidth, boolean isTop, Paint paint) {
        drawStroke(canvas, rect.left, rect.top, rect.right, rect.bottom, radii, strokeWidth, isTop, paint);
    }

    public static void drawStroke(Canvas canvas, float left, float top, float right, float bottom,
                                     float radii, float strokeWidth, boolean isTop, Paint paint) {
        final float strokeHalf = strokeWidth / 2f;
        canvas.save();
        if (isTop) {
            if (canvas.clipRect(left - strokeHalf, top, right + strokeHalf, MathUtils.clamp(top + radii * 2, top, bottom))) {
                canvas.drawRoundRect(
                    left - strokeHalf,
                    top + strokeHalf,
                    right + strokeHalf,
                    bottom + strokeHalf,
                    radii, radii,
                    paint
                );
            }
        } else {
            if (canvas.clipRect(left - strokeHalf, MathUtils.clamp(bottom - radii * 2, top, bottom), right + strokeHalf, bottom)) {
                canvas.drawRoundRect(
                    left - strokeHalf,
                    top - strokeHalf,
                    right + strokeHalf,
                    bottom - strokeHalf,
                    radii, radii,
                    paint
                );
            }
        }
        canvas.restore();
    }

    /** Only floating, rounded glass that Telegram outlines or shadows itself; flat bars keep their look. */
    private boolean solegramPreviewLook() {
        if (!com.solegram.messenger.SolegramGlass.previewLook()) {
            return false;
        }
        if (inAppKeyboardOptimization || strokeColorTop == 0 && strokeColorBottom == 0 && Color.alpha(shadowColor) == 0) {
            return false;
        }
        // floating pills and buttons only: panels rounded at the top (keyboards, sheets) keep their look
        for (float r : boundProps.radii) {
            if (r < dp(6)) {
                return false;
            }
        }
        return true;
    }

    /** Solegram: the colours it was given (live glass fills with them where it has no picture). */
    public BlurredBackgroundColorProvider solegramColorProvider() {
        return colorProvider;
    }

    // no outline of its own while something else draws one over it (the liquid menu's rim)
    protected boolean solegramStrokeHidden;

    public void solegramSetStrokeHidden(boolean hidden) {
        if (solegramStrokeHidden != hidden) {
            solegramStrokeHidden = hidden;
            invalidateSelf();
        }
    }

    // the element's own outline widths, before the outline brightness setting
    private float solegramStrokeWidthTop, solegramStrokeWidthBottom;

    private void solegramApplyStrokeWidth() {
        final float top = com.solegram.messenger.SolegramGlass.highlightWidth(solegramStrokeWidthTop, true);
        final float bottom = com.solegram.messenger.SolegramGlass.highlightWidth(solegramStrokeWidthBottom, false);
        if (top != boundProps.strokeWidthTop || bottom != boundProps.strokeWidthBottom) {
            boundProps.strokeWidthTop = top;
            boundProps.strokeWidthBottom = bottom;
            rimFromColors = null;
        }
    }
    // endregion



    /* Liquid glass and the glass settings */

    private boolean liquidGlassEffectAllowed;
    private int glassSettingsGeneration = GlassEngine.getGlassSettingsGenerationId();

    /** The screen wants the liquid glass here: it is drawn while the glass settings have it on (Android 13+). */
    public void setLiquidGlassEffectAllowed() {
        if (!liquidGlassEffectAllowed) {
            liquidGlassEffectAllowed = true;
            implInvalidated = true;
        }
    }

    private boolean isLiquidGlassEffectEnabled() {
        return (liquidGlassEffectAllowed || solegramAutoLiquid) && getGlassSettings().isLiquidGlassEnabled && Build.VERSION.SDK_INT >= 33;
    }

    /**
     * Solegram: a button or a pill of glass (small and round) is liquid glass wherever it is, as before Telegram 13.2,
     * which left some of them (the profile's buttons and others) only blurred. Panels and sheets keep their look.
     */
    private boolean solegramAutoLiquid;

    private void solegramCheckAutoLiquid() {
        boolean auto = false;
        if (com.solegram.messenger.SolegramConfig.glassOn && !boundProps.boundsWithPadding.isEmpty()) {
            final float w = boundProps.body.width(), h = boundProps.body.height();
            float minRadius = Float.MAX_VALUE;
            for (float r : boundProps.radii) {
                minRadius = Math.min(minRadius, r);
            }
            auto = w > 0 && h > 0 && h <= dp(72) && minRadius >= Math.min(dp(12), h / 2f - 1);
        }
        if (auto != solegramAutoLiquid) {
            solegramAutoLiquid = auto;
            implInvalidated = true;
        }
    }

    private GlassSource pickSource() {
        if (!getGlassSettings().isBlurEnabled) {
            return staticSource;
        }
        return isLiquidGlassEffectEnabled() ? glassSource : frostedSource;
    }

    @Override
    protected void onGlassSettingsChanged(GlassSettings glassSettings) {
        implInvalidated = true;
        // the tint depends on them too
        updateColors();
        invalidateSelf();
    }

    /** Drawables drawn by hand are not reached by the engine: they see a change of the settings when drawn. */
    private void checkGlassSettings() {
        final int generation = GlassEngine.getGlassSettingsGenerationId();
        if (glassSettingsGeneration != generation) {
            glassSettingsGeneration = generation;
            setGlassSettings(GlassEngine.getCurrentGlassSettings());
        }
    }



    /* Display list (the render node implementation records, the others draw directly) */

    @Override
    public boolean shouldHaveDisplayList() {
        return resolveImpl() == renderNodeImpl && renderNodeImpl != null;
    }

    @Override
    public void buildDisplayList() {
        updateDisplayList();
    }

    @Override
    public boolean hasDisplayList() {
        return resolveImpl() != renderNodeImpl || renderNodeImpl == null || renderNodeImpl.hasDisplayList();
    }

    public void updateDisplayList() {
        if (resolveImpl() == renderNodeImpl && renderNodeImpl != null) {
            renderNodeImpl.record();
        }
    }

    /** Records the glass again on its next draw, e.g. when what is behind it changed without a scroll. */
    public void invalidateDisplayList() {
        if (renderNodeImpl != null) {
            renderNodeImpl.invalidate();
        }
    }

    @Override
    protected void onAlphaChanged(int oldAlpha, int alpha) {
        if (renderNodeImpl != null) {
            renderNodeImpl.setAlpha(alpha / 255f);
        }
    }



    // region Solegram: Material glass press (SolegramGlassPress): a spring swell and a soft light at the finger, draw-time only
    private java.lang.ref.WeakReference<android.view.View> sgHostRef;
    private boolean sgPressableFlag = true;
    public float sgScale = 1f, sgLight;
    private float sgLightX, sgLightY;
    public androidx.dynamicanimation.animation.SpringAnimation sgScaleSpring, sgLightSpring;
    private android.graphics.Paint sgLightPaint;
    private final android.graphics.Matrix sgLightMatrix = new android.graphics.Matrix();

    /** The view whose canvas draws this glass (its bounds are in that view's coordinates). */
    public void sgSetHost(android.view.View host) {
        sgHostRef = host != null ? new java.lang.ref.WeakReference<>(host) : null;
    }

    public android.view.View sgHost() {
        return sgHostRef != null ? sgHostRef.get() : null;
    }

    /** Off for glass that is not a button (big islands, panels). */
    public void sgSetPressable(boolean pressable) {
        sgPressableFlag = pressable;
    }

    /** {@link #sgSetPressable}(false), for chains. */
    public BlurredBackgroundDrawable sgNotPressable() {
        sgPressableFlag = false;
        return this;
    }

    public boolean sgPressable() {
        return sgPressableFlag;
    }

    public float sgBoundsLeft() {
        return boundProps.boundsWithPadding.left;
    }

    public float sgBoundsTop() {
        return boundProps.boundsWithPadding.top;
    }

    public void sgLightTo(float x, float y) {
        sgLightX = x;
        sgLightY = y;
    }

    private void sgDrawLight(Canvas canvas) {
        final android.graphics.Rect b = boundProps.boundsWithPadding;
        final float r = Math.max(b.width(), b.height()) * 0.55f;
        if (r <= 1) {
            return;
        }
        if (sgLightPaint == null) {
            sgLightPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            sgLightPaint.setShader(new android.graphics.RadialGradient(0, 0, 1,
                new int[]{0x66FFFFFF, 0x26FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.45f, 1f}, android.graphics.Shader.TileMode.CLAMP));
        }
        final android.graphics.Matrix m = sgLightMatrix;
        m.setScale(r, r);
        m.postTranslate(sgLightX, sgLightY);
        sgLightPaint.getShader().setLocalMatrix(m);
        sgLightPaint.setAlpha(Math.round(255 * sgLight * (getAlpha() / 255f)));
        canvas.save();
        if (boundProps.path != null && !boundProps.path.isEmpty()) {
            canvas.clipPath(boundProps.path);
        } else {
            canvas.clipRect(b);
        }
        canvas.drawCircle(sgLightX, sgLightY, r, sgLightPaint);
        canvas.restore();
    }
    // endregion

    /* Drawing */

    @Override
    public void draw(@NonNull Canvas canvas) {
        final boolean sgPressing = sgScale != 1f || sgLight > 0.004f;
        if (sgPressing) {
            final android.graphics.Rect b = boundProps.boundsWithPadding;
            canvas.save();
            canvas.scale(sgScale, sgScale, b.exactCenterX(), b.exactCenterY());
            sgDrawInner(canvas);
            if (sgLight > 0.004f && !boundProps.boundsWithPadding.isEmpty()) {
                sgDrawLight(canvas);
            }
            canvas.restore();
        } else {
            sgDrawInner(canvas);
        }
    }

    private void sgDrawInner(@NonNull Canvas canvas) {
        checkThemeColors();
        checkGlassSettings();
        if (boundProps.squircleSetting != com.solegram.messenger.ui.SolegramSquircle.enabled()) {
            // the shape switch in the glass settings changed: the shape is made again
            boundProps.build();
            onBoundPropsChanged();
        }
        if (boundProps.boundsWithPadding.isEmpty()) {
            return;
        }

        Impl impl = resolveImpl();
        GlassSource drawn = source;
        if (impl == renderNodeImpl && !canvas.isHardwareAccelerated()) {
            // a capture into a bitmap: the source's own fallback, drawn as such a source is drawn
            drawn = softwareSource(getUnwrappedSource());
            impl = directImpl(drawn);
        }
        impl.draw(canvas, drawn);
        drawRim(canvas, getAlpha() / 255f);
    }

    private static GlassSource softwareSource(GlassSource source) {
        source = unwrap(source);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && source instanceof GlassSourceRenderNode) {
            final GlassSource fallback = ((GlassSourceRenderNode) source).getFallbackSource();
            return fallback != null ? unwrap(fallback) : source;
        }
        return source;
    }

    private Impl impl;
    private boolean implInvalidated = true;
    private GlassSource resolvedFor;
    private boolean resolvedOpaque;

    private final ImplColor colorImpl = new ImplColor();
    private ImplBitmap bitmapImpl;
    private ImplCanvas canvasImpl;
    // typed as Impl: the render node one is only loaded on Android 10+
    private Impl renderNodeImpl;

    /**
     * The implementation for the source as it is now: a wrapped source may change, a tint may become opaque (the glass
     * without blur), the liquid glass may be switched on or off.
     */
    private Impl resolveImpl() {
        if (implInvalidated) {
            final GlassSource picked = pickSource();
            if (source != picked) {
                source = picked;
                invalidateDisplayList();
            }
        }
        final GlassSource unwrapped = getUnwrappedSource();
        final boolean opaque = Color.alpha(backgroundColor) == 255;
        if (impl == null || implInvalidated || resolvedFor != unwrapped || resolvedOpaque != opaque) {
            implInvalidated = false;
            resolvedFor = unwrapped;
            resolvedOpaque = opaque;

            final Impl newImpl;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && source instanceof BlurredBackgroundDrawableViewFactory.DrawableOwner
                    && !(unwrapped instanceof GlassSourceColor) && !(unwrapped instanceof GlassSourceBitmap)) {
                // the source records into its drawables and tells them when to record again
                if (renderNodeImpl == null) {
                    renderNodeImpl = createRenderNodeImpl();
                }
                newImpl = renderNodeImpl;
            } else {
                newImpl = directImpl(unwrapped);
            }
            if (renderNodeImpl != null) {
                renderNodeImpl.setLiquidGlassEnabled(newImpl == renderNodeImpl && isLiquidGlassEffectEnabled());
            }
            if (impl != newImpl && impl != null) {
                impl.discard();
            }
            impl = newImpl;
        }
        return impl;
    }

    /** The implementation drawing the source directly. */
    private Impl directImpl(GlassSource source) {
        source = unwrap(source);
        if (Color.alpha(backgroundColor) == 255 || source instanceof GlassSourceColor) {
            return colorImpl;
        }
        if (source instanceof GlassSourceBitmap) {
            if (bitmapImpl == null) {
                bitmapImpl = new ImplBitmap();
            }
            return bitmapImpl;
        }
        if (canvasImpl == null) {
            canvasImpl = new ImplCanvas();
        }
        return canvasImpl;
    }

    @RequiresApi(api = Build.VERSION_CODES.Q)
    private Impl createRenderNodeImpl() {
        final Impl impl = new ImplRenderNode();
        impl.setClipToOutline(clipToOutline);
        impl.setAlpha(getAlpha() / 255f);
        impl.onBoundPropsChanged();
        return impl;
    }

    private abstract static class Impl {
        abstract void draw(Canvas canvas, GlassSource source);

        void discard() {

        }

        /* The render node implementation's own */

        void setClipToOutline(boolean clipToOutline) {

        }

        void setAlpha(float alpha) {

        }

        void invalidate() {

        }

        boolean hasDisplayList() {
            return true;
        }

        void record() {

        }

        void setLiquidGlassEnabled(boolean enabled) {

        }

        void onBoundPropsChanged() {

        }

        void onColorsChanged() {

        }
    }

    /** An opaque tint or a color source: the fill and the shadow as a nine-patch, baked once per color. */
    private final class ImplColor extends Impl {
        private final Blur3HashImpl hashBuilder = new Blur3HashImpl();
        private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect ninePatchPadding = new Rect();
        private NinePatchDrawable ninePatch;
        private long ninePatchHash;
        private final Bitmap[] ninePatchRef = new Bitmap[1];

        @Override
        void draw(Canvas canvas, GlassSource source) {
            final GlassSource unwrapped = unwrap(source);
            final int sourceColor = Color.alpha(backgroundColor) != 255 && unwrapped instanceof GlassSourceColor
                ? ((GlassSourceColor) unwrapped).getColor() : 0;
            drawFill(canvas, ColorUtils.compositeColors(backgroundColor, sourceColor));
        }

        /** The fill (may be transparent: the shadow alone) in the shape. */
        void drawFill(Canvas canvas, int fillColor) {
            if (Color.alpha(fillColor) == 0 && Color.alpha(shadowColor) == 0) {
                return;
            }
            if (boundProps.shaped()) {
                // not sliceable: the path with its shadow
                final float alpha = getAlpha() / 255f;
                arrowPaint.setColor(Theme.multAlpha(fillColor, alpha));
                final int shadow = Theme.multAlpha(shadowColor, alpha * shadowAlpha);
                if (Color.alpha(shadow) != 0) {
                    arrowPaint.setShadowLayer(shadowLayerRadius, shadowLayerDx, shadowLayerDy, shadow);
                } else {
                    arrowPaint.clearShadowLayer();
                }
                canvas.drawPath(boundProps.path, arrowPaint);
                return;
            }
            final NinePatchDrawable ninePatch = check(fillColor);
            final Rect b = boundProps.boundsWithPadding;
            ninePatch.setBounds(
                b.left - ninePatchPadding.left,
                b.top - ninePatchPadding.top,
                b.right + ninePatchPadding.right,
                b.bottom + ninePatchPadding.bottom
            );
            ninePatch.setAlpha(getAlpha());
            ninePatch.draw(canvas);
        }

        /** The fill (may be transparent) with the shadow, for the current radii and shadow. */
        NinePatchDrawable check(int fillColor) {
            hashBuilder.start();
            hashBuilder.add(fillColor);
            hashBuilder.add(shadowColor);
            hashBuilder.add(boundProps.radii);
            hashBuilder.addF(shadowLayerRadius);
            hashBuilder.addF(shadowLayerDx);
            hashBuilder.addF(shadowLayerDy);
            final long hash = hashBuilder.get();

            if (ninePatch == null || ninePatchHash != hash) {
                ninePatchHash = hash;
                final int colorHint = Color.alpha(fillColor) == 255 ? fillColor : NinePatchBuilder.NO_COLOR;
                ninePatch = NinePatchBuilder.createNinePatch(
                    ninePatchRef,
                    fillColor,
                    boundProps.radii,
                    shadowLayerRadius,
                    shadowColor,
                    shadowLayerDx,
                    shadowLayerDy,
                    colorHint
                );
                ninePatch.getPadding(ninePatchPadding);
            }
            return ninePatch;
        }
    }

    /** A bitmap source: its shader in the shape, over the shadow of a transparent nine-patch. */
    private final class ImplBitmap extends Impl {
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix shaderMatrix = new Matrix();
        private WeakReference<Bitmap> bitmapInShader = new WeakReference<>(null);
        private @Nullable BitmapShader bitmapShader;

        {
            bitmapPaint.setFilterBitmap(true);
        }

        @Override
        void draw(Canvas canvas, GlassSource s) {
            final GlassSourceBitmap source = (GlassSourceBitmap) unwrap(s);
            final int alpha = getAlpha();
            final Bitmap newBitmap = source.getBitmap();
            if (newBitmap != bitmapInShader.get()) {
                bitmapInShader = new WeakReference<>(newBitmap);
                if (newBitmap != null && !newBitmap.isRecycled()) {
                    bitmapShader = new BitmapShader(newBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    bitmapPaint.setShader(bitmapShader);
                } else {
                    bitmapShader = null;
                    bitmapPaint.setShader(null);
                }
            }

            if (Color.alpha(shadowColor) > 0) {
                colorImpl.drawFill(canvas, 0);
            }

            if (bitmapShader != null && newBitmap != null && !newBitmap.isRecycled() && alpha > 0) {
                shaderMatrix.set(source.getMatrix());
                shaderMatrix.postTranslate(-getSourceOffsetX(), -getSourceOffsetY());
                bitmapShader.setLocalMatrix(shaderMatrix);
                bitmapPaint.setAlpha(alpha);
                boundProps.draw(canvas, bitmapPaint);
            }

            final int backgroundColor = Theme.multAlpha(BlurredBackgroundDrawable.this.backgroundColor, alpha / 255f);
            if (Color.alpha(backgroundColor) > 0) {
                fillPaint.setColor(backgroundColor);
                boundProps.draw(canvas, fillPaint);
            }
        }
    }

    /** Any source: drawn into the shape on every draw, under the tint. */
    private final class ImplCanvas extends Impl {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        {
            shadowPaint.setColor(0);
        }

        @Override
        void draw(Canvas canvas, GlassSource source) {
            final int alpha = getAlpha();
            if (alpha == 0) {
                return;
            }

            final int backgroundColor = Theme.multAlpha(BlurredBackgroundDrawable.this.backgroundColor, alpha / 255f);
            if (Color.alpha(shadowColor) > 0 && alpha == 255 && shadowAlpha > 0) {
                shadowPaint.setShadowLayer(shadowLayerRadius, shadowLayerDx, shadowLayerDy, Theme.multAlpha(shadowColor, shadowAlpha));
                boundProps.drawShadows(canvas, shadowPaint, inAppKeyboardOptimization);
            }

            final Rect b = boundProps.boundsWithPadding;
            final float sL = b.left + getSourceOffsetX();
            final float sT = b.top + getSourceOffsetY();
            final float sR = b.right + getSourceOffsetX();
            final float sB = b.bottom + getSourceOffsetY();

            final boolean needSaveLayer = alpha != 255;
            if (needSaveLayer) {
                canvas.saveLayerAlpha(b.left, b.top, b.right, b.bottom, alpha);
            }

            canvas.save();
            canvas.clipPath(boundProps.path);
            canvas.translate(b.left, b.top);
            canvas.translate(-sL, -sT);
            source.draw(canvas, sL, sT, sR, sB);
            canvas.restore();

            if (Color.alpha(backgroundColor) > 0) {
                fillPaint.setColor(backgroundColor);
                boundProps.draw(canvas, fillPaint);
            }

            if (needSaveLayer) {
                canvas.restore();
            }
        }
    }

    /**
     * A source that keeps track of its drawables (Android 10+): recorded into a render node, recorded again when the
     * source, the bounds, the position or the colors change. The liquid glass effect works on the recorded source.
     */
    @RequiresApi(api = Build.VERSION_CODES.Q)
    private final class ImplRenderNode extends Impl {
        // a 1dp blur in the design
        private final float OUTLINE_SHADOW_RADIUS = dpf2(0.55f);

        private final Outline outline = new Outline();
        private final Rect outlineRect = new Rect();
        private final RenderNode renderNode = new RenderNode("BlurredNode");
        private final RenderNode renderNodeFill = new RenderNode("BlurredFill");
        private final Paint paintShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private LiquidGlassEffect liquidGlassEffect;
        private boolean invalidated = true;
        private boolean clipToOutline = true;
        private final RectF sourceBounds = new RectF();

        /** How much the lens is downsampled: as the source is. */
        private int getLensDownsample() {
            if (true) {
                return 1; // Solegram: the lens at full resolution, as before Telegram 13.2
            }
            if (liquidGlassEffect == null || Build.VERSION.SDK_INT < 33 || !(source instanceof GlassFadeBlurredDrawable.GlassFadeDownsampledSource)) {
                return 1;
            }
            final GlassFadeBlurredDrawable.GlassFadeDownsampledSource downsampled = (GlassFadeBlurredDrawable.GlassFadeDownsampledSource) source;
            if (!downsampled.isDownsampledSourceSupported()) {
                return 1;
            }
            return Math.max(downsampled.getDownsample(), 1);
        }

        ImplRenderNode() {
            renderNode.setClipToOutline(true);
            renderNode.setClipToBounds(true);
            paintShadow.setColor(0);
        }

        @Override
        void setClipToOutline(boolean clipToOutline) {
            this.clipToOutline = clipToOutline;
            // the arrow's path is not an outline every Android clips by: the canvas clips it
            renderNode.setClipToOutline(clipToOutline && !boundProps.shaped() && !boundProps.squircle);
        }

        @Override
        void setAlpha(float alpha) {
            renderNode.setAlpha(alpha);
        }

        @Override
        void invalidate() {
            invalidated = true;
        }

        @Override
        boolean hasDisplayList() {
            return renderNode.hasDisplayList();
        }

        @Override
        void setLiquidGlassEnabled(boolean enabled) {
            if (enabled == (liquidGlassEffect != null) || Build.VERSION.SDK_INT < 33) {
                return;
            }
            if (enabled) {
                liquidGlassEffect = new LiquidGlassEffect(renderNodeFill);
            } else {
                liquidGlassEffect = null;
                renderNodeFill.setRenderEffect(null);
            }
            invalidated = true;
        }

        @Override
        void onBoundPropsChanged() {
            final Rect b = boundProps.boundsWithPadding;
            outlineRect.set(0, 0, b.width(), b.height());
            getOutline(outline, outlineRect, boundProps.radii);
            outline.setAlpha(1);

            if (!b.isEmpty()) {
                renderNodeFill.setPosition(0, 0, b.width(), b.height());
                renderNode.setPosition(0, 0, b.width(), b.height());
                renderNode.setOutline(outline);
                renderNode.setClipToOutline(clipToOutline && !boundProps.shaped() && !boundProps.squircle);
                invalidated = true;
            }
        }

        @Override
        void onColorsChanged() {
            invalidated = true;
        }

        @Override
        void record() {
            invalidated = false;
            final Rect b = boundProps.boundsWithPadding;
            final float sL = b.left + getSourceOffsetX();
            final float sT = b.top + getSourceOffsetY();
            final float sR = b.right + getSourceOffsetX();
            final float sB = b.bottom + getSourceOffsetY();

            // the lens works in the pixels of the source, on their grid, as a progressive blur does
            final int downsample = getLensDownsample();
            final float originX, originY;
            if (downsample > 1) {
                final GlassFadeBlurredDrawable.GlassFadeDownsampledSource downsampled = (GlassFadeBlurredDrawable.GlassFadeDownsampledSource) source;
                originX = GlassFadeBlurredDrawable.alignDownsampleOrigin(sL, downsampled.getDownsampleOffsetX(), downsample) - downsample;
                originY = GlassFadeBlurredDrawable.alignDownsampleOrigin(sT, downsampled.getDownsampleOffsetY(), downsample) - downsample;
                renderNodeFill.setPosition(0, 0,
                    (int) Math.ceil((sR - originX) / downsample) + 1,
                    (int) Math.ceil((sB - originY) / downsample) + 1);
            } else {
                originX = sL;
                originY = sT;
                renderNodeFill.setPosition(0, 0, b.width(), b.height());
            }
            renderNodeFill.setPivotX(0f);
            renderNodeFill.setPivotY(0f);
            renderNodeFill.setScaleX(downsample);
            renderNodeFill.setScaleY(downsample);
            renderNodeFill.setTranslationX(originX - sL);
            renderNodeFill.setTranslationY(originY - sT);

            if (liquidGlassEffect != null && Build.VERSION.SDK_INT >= 33) {
                // a custom outline: the shader's edge light (by its rounded rect) is off, drawRim lays it along the path
                liquidGlassEffect.setRimOff(boundProps.hasCustom);
                final RectF body = boundProps.body;
                final int thickness = Math.max(Math.min(
                    boundProps.liquidThickness <= 0 ? dp(11) : boundProps.liquidThickness,
                    (int) (Math.min(body.width(), body.height()) / 5)), 1);

                if (boundProps.hasArrow()) {
                    // the stripe the arrow changes, with the lens' band past its fillets, but clear of the corners
                    final float stripe = Math.max(boundProps.arrowHalfBase, Math.min(boundProps.arrowHalfBase + thickness + 1,
                        Math.min(boundProps.arrowFreeStart, boundProps.arrowFreeEnd)));
                    liquidGlassEffect.setArrow(
                        boundProps.arrowAxisX() - body.centerX(), boundProps.arrowAxisY() - body.centerY(),
                        boundProps.arrowDirX(), boundProps.arrowDirY(),
                        boundProps.arrowHeight, Math.min(boundProps.arrowTipRadius, boundProps.arrowHeight), boundProps.arrowFilletRadius,
                        stripe);
                } else {
                    liquidGlassEffect.clearArrow();
                }
                final com.solegram.messenger.ui.SolegramSquircle.Shape shape = boundProps.squircleShape;
                final boolean squircle = boundProps.squircle && !shape.isEmpty();
                if (squircle) {
                    liquidGlassEffect.setSquircle(shape.a0, shape.h0, shape.beta, shape.gamma, shape.rx, shape.ry, shape.exponent);
                } else {
                    liquidGlassEffect.setSquircle(0, 0, 0, 0, 0, 0, 2);
                }
                liquidGlassEffect.update(
                    body.width(), body.height(),
                    body.left - b.left, body.top - b.top,
                    squircle ? shape.radius : boundProps.shaderRadii[0], squircle ? shape.radius : boundProps.shaderRadii[2],
                    squircle ? shape.radius : boundProps.shaderRadii[4], squircle ? shape.radius : boundProps.shaderRadii[6],
                    thickness,
                    boundProps.liquidIntensity,
                    boundProps.liquidIndex,
                    backgroundColor,
                    originX - sL, originY - sT,
                    downsample
                );
            }

            Canvas c = renderNodeFill.beginRecording();
            if (downsample > 1) {
                sourceBounds.set(sL, sT, sR, sB);
                ((GlassFadeBlurredDrawable.GlassFadeDownsampledSource) source).drawDownsampled(c, sourceBounds, downsample, originX, originY);
            } else {
                c.save();
                c.translate(-sL, -sT);
                source.draw(c, sL, sT, sR, sB);
                c.restore();
            }
            renderNodeFill.endRecording();

            c = renderNode.beginRecording();
            if (Color.alpha(backgroundColor) == 255) {
                // nothing shows through an opaque tint (the glass without blur)
                c.drawColor(backgroundColor);
            } else {
                c.drawRenderNode(renderNodeFill);
                if (liquidGlassEffect == null && Color.alpha(backgroundColor) != 0) {
                    c.drawColor(backgroundColor);
                }
            }
            renderNode.endRecording();
        }

        @Override
        void draw(Canvas canvas, GlassSource source) {
            if (!renderNode.hasDisplayList() || invalidated) {
                record();
            }

            if (solegramPreviewLook() && boundProps.padding > 0) {
                // Solegram: the preview's soft floating shadow, kept inside the room (padding) around the element
                final int color = Theme.multAlpha(com.solegram.messenger.SolegramGlass.previewShadowColor(), renderNode.getAlpha() * shadowAlpha);
                if (Color.alpha(color) != 0) {
                    // the whole soft edge stays inside that room: a shadow cut off by the element's bounds read as a dark box
                    final float radius = Math.min(dp(10), boundProps.padding / 2.1f);
                    paintShadow.setShadowLayer(radius, 0, radius * 0.3f, color);
                    boundProps.drawShadows(canvas, paintShadow, inAppKeyboardOptimization);
                }
            } else {
                final int color = Theme.multAlpha(shadowColor, renderNode.getAlpha() * shadowAlpha);
                if (Color.alpha(color) != 0) {
                    paintShadow.setShadowLayer(shadowLayerRadius, shadowLayerDx, shadowLayerDy, color);
                    boundProps.drawShadows(canvas, paintShadow, inAppKeyboardOptimization);
                }
            }
            final int outlineShadow = Theme.multAlpha(outlineShadowColor, renderNode.getAlpha() * shadowAlpha);
            if (Color.alpha(outlineShadow) != 0) {
                paintShadow.setShadowLayer(OUTLINE_SHADOW_RADIUS, 0, 0, outlineShadow);
                boundProps.drawShadows(canvas, paintShadow, inAppKeyboardOptimization);
            }

            final Rect b = boundProps.boundsWithPadding;
            canvas.save();
            if (boundProps.shaped() || boundProps.squircle && clipToOutline) {
                // the canvas clips a shape the render node's outline cannot (before Android 13)
                canvas.clipPath(boundProps.path);
            }
            canvas.translate(b.left, b.top);
            canvas.drawRenderNode(renderNode);
            canvas.restore();
        }

        @Override
        void discard() {
            renderNode.discardDisplayList();
            renderNodeFill.discardDisplayList();
            invalidated = true;
        }
    }
}
