package com.frank1o3.franklylib.client.gui;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import org.jetbrains.annotations.Nullable;
import com.mojang.blaze3d.platform.InputConstants;

import com.frank1o3.franklylib.client.gui.animation.FranklyUiAnimation;
import com.frank1o3.franklylib.client.gui.animation.FranklyUiAnimations;
import com.frank1o3.franklylib.client.gui.style.FranklyUiStyle;
import com.frank1o3.franklylib.client.gui.style.FranklyUiStyles;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A generic, reusable floating-point slider widget targeting Minecraft 26.2 /
 * Fabric.
 *
 * <p>
 * Uses {@link GuiGraphicsExtractor} and the event-based input API
 * ({@link MouseButtonEvent},
 * {@link KeyEvent}) introduced in Minecraft 26.x, matching the patterns used by
 * {@code WildfireSlider} in the Wildfire mod.
 *
 * <p>
 * The widget knows nothing about game-specific logic. Construct via the fluent
 * {@link Builder}:
 * 
 * <pre>{@code
 * FranklySlider slider = FranklySlider.builder()
 *         .bounds(x, y, 200, 20)
 *         .range(0.1, 16.0)
 *         .step(0.1)
 *         .initialValue(1.0)
 *         .label(Component.literal("Scale"))
 *         .formatter(v -> Component.literal(String.format("%.1fx", v)))
 *         .onValueChanged(v -> {
 *         })
 *         .onValueCommitted(v -> {
 *         })
 *         .build();
 * }</pre>
 */
@Environment(EnvType.CLIENT)
public final class FranklySlider extends AbstractWidget implements FranklyDepthAware, FranklyTooltipSource {

    // -------------------------------------------------------------------------
    // Visual constants
    // -------------------------------------------------------------------------

    /** ARGB colour of the track background. */
    private static final int COLOR_TRACK_BG = 0x88_222222;
    /** ARGB colour of the filled track portion (normal). */
    private static final int COLOR_FILL_ACTIVE = 0xB4_222266;
    /** ARGB colour of the filled track portion when disabled. */
    private static final int COLOR_FILL_DISABLED = 0xB4_111133;
    /** ARGB colour of the thumb indicator. */
    private static final int COLOR_THUMB = 0x78_FFFFFF;
    /** Default text colour. */
    private static final int COLOR_TEXT_NORMAL = 0xFF_FFFFFF;
    /** Text colour when disabled. */
    private static final int COLOR_TEXT_DISABLED = 0xFF_666666;

    /**
     * Inset from the widget left/right edges used to define the draggable track
     * area.
     * Matches WildfireSlider's convention of 4 px each side.
     */
    private static final int TRACK_INSET = 4;
    /** Half-width of the thumb rectangle in pixels. */
    private static final int THUMB_HALF_W = 1;
    /** Vertical inset applied to the filled area and thumb (1 px each side). */
    private static final int FILL_V_INSET = 1;

    // -------------------------------------------------------------------------
    // Configuration (set once at construction time)
    // -------------------------------------------------------------------------

    private final double min;
    private final double max;
    private final double step;
    private final @Nullable Double resetValue;
    private final Component label;
    private final Function<Double, Component> formatter;
    private final Consumer<Double> onValueChanged;
    private final Consumer<Double> onValueCommitted;
    private final @Nullable Identifier animation;
    private final @Nullable Identifier style;
    private final @Nullable String variant;
    private final @Nullable Component tooltip;

    // -------------------------------------------------------------------------
    // Mutable state
    // -------------------------------------------------------------------------

    /**
     * Normalised position in {@code [0, 1]}.
     * The logical value is derived on demand; this is the only mutable field
     * for the slider position, matching WildfireSlider's single-field design.
     */
    private double normalized;

    /** True while the configured right-click reset press is being released. */
    private boolean resetClick;

    /**
     * True when a user interaction changed the snapped value and that change
     * has not yet been committed. This prevents no-op releases and Enter presses
     * from invoking {@link #onValueCommitted}.
     */
    private boolean hasUncommittedChange;

    // -------------------------------------------------------------------------
    // Constructor (private – use Builder)
    // -------------------------------------------------------------------------

    private FranklySlider(Builder b) {
        super(b.x, b.y, b.width, b.height, Component.empty());

        this.min = b.min;
        this.max = b.max;
        this.step = b.step;
        this.resetValue = b.resetValue == null ? null
                : snapToStep(Math.clamp(b.resetValue, b.min, b.max));
        this.label = b.label;
        this.formatter = b.formatter != null ? b.formatter
                : v -> Component.literal(String.format("%.2f", v));
        this.onValueChanged = b.onValueChanged != null ? b.onValueChanged : v -> {
        };
        this.onValueCommitted = b.onValueCommitted != null ? b.onValueCommitted : v -> {
        };
        this.animation = b.animation;
        this.style = b.style;
        this.variant = b.variant;
        this.tooltip = b.tooltip;
        this.zIndex = b.zIndex != null ? b.zIndex
                : FranklyUiStyles.resolveComponent(b.style, "slider", b.variant,
                        FranklyUiStyles.ComponentState.IDLE, FranklyUiStyle.DEFAULT).zIndex();

        // Set initial normalised position (clamped + snapped).
        setNormalized(toNormalized(snapToStep(Math.clamp(b.initialValue, min, max))));
        // Synchronise the widget message so narration works from the start.
        refreshMessage();
    }

    private int zIndex;

    @Override
    public int getZIndex() {
        return zIndex;
    }

    @Override
    public void setZIndex(int zIndex) {
        this.zIndex = zIndex;
    }

    @Override
    public @Nullable Component getFranklyTooltip() {
        return tooltip;
    }

    @Override
    public boolean isFranklyTooltipHovered(double mouseX, double mouseY) {
        return tooltip != null && visible && active && isMouseOver(mouseX, mouseY);
    }

    // =========================================================================
    // Public builder entry-point
    // =========================================================================

    /** Returns a new {@link Builder} for constructing a {@link FranklySlider}. */
    public static Builder builder() {
        return new Builder();
    }

    // =========================================================================
    // Value API
    // =========================================================================

    /**
     * Returns the current logical value, snapped and clamped to {@code [min, max]}.
     */
    public double getValue() {
        return snapToStep(toLogical(normalized));
    }

    /**
     * Sets the slider to the given logical value.
     * The value is clamped and snapped automatically.
     */
    public void setValue(double value) {
        setNormalized(toNormalized(snapToStep(Math.clamp(value, min, max))));
        refreshMessage();
    }

    /**
     * Returns the current normalised position in {@code [0, 1]}.
     */
    public double getNormalized() {
        return normalized;
    }

    /**
     * Sets the slider from a normalised {@code [0, 1]} value.
     * The underlying logical value is snapped to the step grid.
     */
    public void setNormalized(double norm) {
        double clamped = Math.clamp(norm, 0.0, 1.0);
        this.normalized = toNormalized(snapToStep(toLogical(clamped)));
    }

    // =========================================================================
    // Rendering (MC 26.2 – uses extractWidgetRenderState + GuiGraphicsExtractor)
    // =========================================================================

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
        if (!visible) {
            return;
        }
        boolean hoveredOrFocused = FranklyInputPriority.isHoveredOrFocused(this, isHovered(), isFocused());
        boolean hovered = FranklyInputPriority.isHovered(this, isHovered());
        FranklyUiStyles.ComponentState state = FranklyUiStyles.ComponentState.interactionState(
                active, hovered, isFocused());
        Font font = Minecraft.getInstance().font;
        FranklyUiAnimation frame = FranklyUiAnimations.beginTransform(graphics, this, animation,
                hoveredOrFocused, active, getX() + width / 2f, getY() + height / 2f);

        FranklyUiStyle uiStyle = FranklyUiStyles.resolveComponent(style, "slider", variant, state,
                new FranklyUiStyle(COLOR_TRACK_BG, COLOR_TRACK_BG, COLOR_TRACK_BG, 0,
                        COLOR_TEXT_NORMAL, COLOR_TEXT_DISABLED, COLOR_FILL_ACTIVE, TRACK_INSET,
                        FranklyUiStyle.BorderType.NONE, 0, 0));
        uiStyle.withAlpha(frame.alpha()).drawBox(graphics, getX(), getY(), width, height, hoveredOrFocused, active);

        int fillRight = getX() + TRACK_INSET + (int) (normalized * (width - TRACK_INSET * 2));
        graphics.fill(
                getX() + FILL_V_INSET, getY() + FILL_V_INSET,
                fillRight - FILL_V_INSET, getY() + height - FILL_V_INSET,
                FranklyUiAnimations.applyAlpha(active ? uiStyle.accentColor() : COLOR_FILL_DISABLED, frame.alpha()));

        if (active) {
            int thumbCx = getX() + TRACK_INSET + (int) (normalized * (width - TRACK_INSET * 2));
            graphics.fill(
                    thumbCx - THUMB_HALF_W, getY() + FILL_V_INSET,
                    thumbCx + THUMB_HALF_W, getY() + height - FILL_V_INSET,
                    FranklyUiAnimations.applyAlpha(COLOR_THUMB, frame.alpha()));
        }

        int textColor = FranklyUiAnimations.applyAlpha(active ? uiStyle.textColor() : uiStyle.disabledTextColor(), frame.alpha());
        int textLeft = getX() + uiStyle.padding();
        int textRight = getX() + width - uiStyle.padding();
        FranklyGuiUtils.drawFittedText(FranklyGuiUtils.Justify.CENTER, graphics, font, getMessage(),
                textLeft, getY(), textRight, getY() + height, textColor);

        FranklyUiAnimations.endTransform(graphics);
    }

    // =========================================================================
    // Mouse input (MC 26.2 event-based API)
    // =========================================================================

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.isRightMouse() && resetValue != null) {
            resetClick = true;
            applyNormAndNotify(toNormalized(resetValue));
            commit();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        if (event.isRightMouse() && resetValue != null) {
            resetClick = true;
            applyNormAndNotify(toNormalized(resetValue));
            commit();
            return;
        }
        applyMouseX(event.x());
    }

    @Override
    protected void onDrag(MouseButtonEvent event, double deltaX, double deltaY) {
        if (resetClick) return;
        applyMouseX(event.x());
    }

    @Override
    public void onRelease(MouseButtonEvent event) {
        resetClick = false;
        commit();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (!active || !FranklyInputPriority.isHovered(this, isHovered())) {
            return false;
        }
        nudge(Math.signum(vertical));
        commit();
        return true;
    }

    // =========================================================================
    // Keyboard input (MC 26.2 event-based API)
    // =========================================================================

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_LEFT) {
            nudge(-1.0);
            return true;
        }
        if (key == InputConstants.KEY_RIGHT) {
            nudge(1.0);
            return true;
        }
        if (key == InputConstants.KEY_HOME) {
            applyNormAndNotify(0.0);
            commit();
            return true;
        }
        if (key == InputConstants.KEY_END) {
            applyNormAndNotify(1.0);
            commit();
            return true;
        }
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            commit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
            commit();
            return true;
        }
        return super.keyReleased(event);
    }

    // =========================================================================
    // Narration
    // =========================================================================

    @Override
    protected MutableComponent createNarrationMessage() {
        return Component.translatable("gui.narrate.slider", getMessage());
    }

    @Override
    public void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, createNarrationMessage());
        if (tooltip != null) {
            output.add(NarratedElementType.HINT, tooltip);
        }
        if (active) {
            if (isFocused()) {
                output.add(NarratedElementType.USAGE,
                        Component.translatable("narration.slider.usage.focused"));
            } else {
                output.add(NarratedElementType.USAGE,
                        Component.translatable("narration.slider.usage.hovered"));
            }
        }
    }

    // =========================================================================
    // Private helpers
    // =========================================================================

    /**
     * Translates a raw mouse X coordinate into a normalised slider position,
     * snaps it, fires {@link #onValueChanged}, and refreshes the label.
     */
    private void applyMouseX(double mouseX) {
        double trackWidth = width - TRACK_INSET * 2;
        if (trackWidth <= 0) {
            return;
        }
        double raw = (mouseX - (getX() + TRACK_INSET)) / trackWidth;
        applyNormAndNotify(raw);
    }

    /**
     * Moves the slider by {@code direction} discrete steps, fires
     * {@link #onValueChanged}, and refreshes the label.
     *
     * @param direction positive to increase, negative to decrease
     */
    private void nudge(double direction) {
        // Work in normalised space to avoid float precision issues when step is small.
        double normStep = step / (max - min);
        applyNormAndNotify(normalized + direction * normStep);
    }

    /**
     * Clamps + snaps {@code norm} into the slider position. If the snapped value
     * changed, marks it pending, fires {@link #onValueChanged}, and refreshes
     * the label.
     */
    private void applyNormAndNotify(double norm) {
        double previousValue = getValue();
        setNormalized(norm);
        if (Double.compare(previousValue, getValue()) == 0) {
            return;
        }
        hasUncommittedChange = true;
        refreshMessage();
        onValueChanged.accept(getValue());
    }

    /**
     * Fires {@link #onValueCommitted} only for a pending user change.
     */
    private void commit() {
        if (!hasUncommittedChange) {
            return;
        }
        hasUncommittedChange = false;
        onValueCommitted.accept(getValue());
    }

    /**
     * Rebuilds the widget's internal message component from the formatter + label.
     */
    private void refreshMessage() {
        Component formatted = formatter.apply(getValue());
        if (label != null) {
            setMessage(Component.empty().copy().append(label).append(": ").append(formatted));
        } else {
            setMessage(formatted);
        }
    }

    // -------------------------------------------------------------------------
    // Value conversion helpers
    // -------------------------------------------------------------------------

    private double toLogical(double norm) {
        return Mth.lerp(norm, min, max);
    }

    private double toNormalized(double logical) {
        double range = max - min;
        return range == 0.0 ? 0.0 : Math.clamp((logical - min) / range, 0.0, 1.0);
    }

    private double snapToStep(double value) {
        if (step <= 0.0) {
            return Math.clamp(value, min, max);
        }
        double steps = Math.round((value - min) / step);
        return Math.clamp(min + steps * step, min, max);
    }

    // =========================================================================
    // Builder
    // =========================================================================

    /**
     * Fluent builder for {@link ScaleSlider}.
     */
    @SuppressWarnings("UnusedReturnValue")
    public static final class Builder {

        private int x, y;
        private int width = 200;
        private int height = 20;

        private double min = 0.0;
        private double max = 1.0;
        private double step = 0.01;
        private double initialValue = 0.0;
        private @Nullable Double resetValue;

        private @Nullable Identifier animation;
        private @Nullable Identifier style;
        private @Nullable String variant;
        private @Nullable Component tooltip;

        private Component label;
        private Function<Double, Component> formatter;

        private Consumer<Double> onValueChanged;
        private Consumer<Double> onValueCommitted;

        private Builder() {
        }

        /**
         * Sets the on-screen position and size.
         *
         * @param x      left edge in screen pixels
         * @param y      top edge in screen pixels
         * @param width  total widget width
         * @param height total widget height
         */
        public Builder bounds(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            return this;
        }

        /**
         * Sets the logical value range.
         *
         * @param min inclusive lower bound
         * @param max inclusive upper bound; must be &gt; {@code min}
         */
        public Builder range(double min, double max) {
            if (max <= min) {
                throw new IllegalArgumentException(
                        "max (" + max + ") must be > min (" + min + ")");
            }
            this.min = min;
            this.max = max;
            return this;
        }

        /**
         * Sets the discrete step size.
         * Pass {@code 0} or a negative value to disable snapping.
         */
        public Builder step(double step) {
            this.step = step;
            return this;
        }

        /** Sets the value shown when the slider is first rendered. */
        public Builder initialValue(double initialValue) {
            this.initialValue = initialValue;
            return this;
        }

        /**
         * Sets an optional value restored by right-clicking the slider. The value
         * is clamped and snapped to the configured range and step.
         */
        public Builder resetValue(double resetValue) {
            this.resetValue = resetValue;
            return this;
        }

        /**
         * Sets the prefix label prepended to the formatted value.
         * Pass {@code null} to show only the formatted value.
         */
        public Builder label(Component label) {
            this.label = label;
            return this;
        }

        /** Sets optional tooltip text, typically a translatable component. */
        public Builder tooltip(@Nullable Component tooltip) {
            this.tooltip = tooltip;
            return this;
        }

        /**
         * Sets the function that converts the current value to the displayed
         * {@link Component}.
         */
        public Builder formatter(Function<Double, Component> formatter) {
            this.formatter = formatter;
            return this;
        }

        /**
         * Convenience overload that accepts a {@code String}-returning function.
         */
        public Builder formatterString(Function<Double, String> formatter) {
            this.formatter = v -> Component.literal(formatter.apply(v));
            return this;
        }

        /**
         * Registers a listener called continuously while dragging or holding a key.
         */
        public Builder onValueChanged(Consumer<Double> callback) {
            this.onValueChanged = callback;
            return this;
        }

        /**
         * Registers a listener called once when the user commits a value
         * (mouse release, Home/End/Enter, or mouse wheel).
         */
        public Builder onValueCommitted(Consumer<Double> callback) {
            this.onValueCommitted = callback;
            return this;
        }

        /** Constructs the {@link FranklySlider}. */
        public FranklySlider build() {
            return new FranklySlider(this);
        }

        public Builder animation(@Nullable Identifier animation) {
            this.animation = animation;
            return this;
        }

        /** Applies a resource-pack style, e.g. {@code modid:settings_slider}. */
        public Builder style(@Nullable Identifier style) {
            this.style = style;
            return this;
        }

        /** Selects a named component variant from the selected UI style. */
        public Builder variant(@Nullable String variant) {
            if (variant != null && variant.isBlank()) {
                throw new IllegalArgumentException("Slider style variant cannot be blank");
            }
            this.variant = variant;
            return this;
        }

        private @Nullable Integer zIndex;

        /** Sets the z-index depth of this slider. */
        public Builder zIndex(int zIndex) {
            this.zIndex = zIndex;
            return this;
        }
    }
}
