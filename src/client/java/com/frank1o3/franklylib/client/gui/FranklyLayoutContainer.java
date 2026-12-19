package com.frank1o3.franklylib.client.gui;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.components.AbstractWidget;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A manually arranged horizontal, vertical, or grid container for FranklyLib widgets.
 * Call {@link #arrange()} after changing its bounds or children; layout is not recomputed
 * every frame.
 */
@Environment(EnvType.CLIENT)
public final class FranklyLayoutContainer {

    private final Direction direction;
    private final int columns;
    private final List<Child> children = new ArrayList<>();
    private int x;
    private int y;
    private int width;
    private int height;
    private int padding;
    private int spacing = 4;
    private Alignment alignment = Alignment.STRETCH;
    private Justification justification = Justification.START;
    private boolean dirty = true;
    private @Nullable FranklyLayoutContainer parent;

    private FranklyLayoutContainer(Direction direction, int columns, int x, int y, int width, int height) {
        this.direction = direction;
        this.columns = columns;
        setBounds(x, y, width, height);
    }

    public static FranklyLayoutContainer vertical(int x, int y, int width, int height) {
        return new FranklyLayoutContainer(Direction.VERTICAL, 1, x, y, width, height);
    }

    public static FranklyLayoutContainer horizontal(int x, int y, int width, int height) {
        return new FranklyLayoutContainer(Direction.HORIZONTAL, 1, x, y, width, height);
    }

    public static FranklyLayoutContainer grid(int x, int y, int width, int height, int columns) {
        if (columns < 1) {
            throw new IllegalArgumentException("Grid columns must be at least one");
        }
        return new FranklyLayoutContainer(Direction.GRID, columns, x, y, width, height);
    }

    public FranklyLayoutContainer setBounds(int x, int y, int width, int height) {
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("Layout dimensions cannot be negative");
        }
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        return invalidate();
    }

    public FranklyLayoutContainer padding(int padding) {
        if (padding < 0) {
            throw new IllegalArgumentException("Layout padding cannot be negative");
        }
        this.padding = padding;
        return invalidate();
    }

    public FranklyLayoutContainer spacing(int spacing) {
        if (spacing < 0) {
            throw new IllegalArgumentException("Layout spacing cannot be negative");
        }
        this.spacing = spacing;
        return invalidate();
    }

    public FranklyLayoutContainer alignItems(Alignment alignment) {
        this.alignment = Objects.requireNonNull(alignment, "alignment");
        return invalidate();
    }

    public FranklyLayoutContainer justifyContent(Justification justification) {
        this.justification = Objects.requireNonNull(justification, "justification");
        return invalidate();
    }

    public FranklyLayoutContainer add(AbstractWidget widget) {
        return add(widget, Dimension.wrap(), Dimension.wrap(), 0);
    }

    public FranklyLayoutContainer add(AbstractWidget widget, Dimension width, Dimension height) {
        return add(widget, width, height, 0);
    }

    public FranklyLayoutContainer add(AbstractWidget widget, Dimension width, Dimension height, int margin) {
        Objects.requireNonNull(widget, "widget");
        children.add(new Child(new WidgetNode(widget), width, height, margin));
        return invalidate();
    }

    public FranklyLayoutContainer add(FranklyLayoutContainer container, Dimension width, Dimension height) {
        Objects.requireNonNull(container, "container");
        Objects.requireNonNull(width, "width");
        Objects.requireNonNull(height, "height");
        if (container == this || container.contains(this)) {
            throw new IllegalArgumentException("FranklyLayoutContainer cannot contain itself");
        }
        if (container.parent != null) {
            throw new IllegalArgumentException("A layout container can only have one parent");
        }
        container.parent = this;
        children.add(new Child(new ContainerNode(container), width, height, 0));
        return invalidate();
    }

    /** Marks measurements and child positions stale after external widget-size changes. */
    public FranklyLayoutContainer invalidate() {
        dirty = true;
        if (parent != null) {
            parent.invalidate();
        }
        return this;
    }

    /** Measures the content's preferred size, including this container's padding and gaps. */
    public Size measure() {
        if (children.isEmpty()) {
            return new Size(padding * 2, padding * 2);
        }
        if (direction == Direction.GRID) {
            int rows = (children.size() + columns - 1) / columns;
            int cellWidth = 0;
            int cellHeight = 0;
            for (Child child : children) {
                cellWidth = Math.max(cellWidth,
                        preferred(child.width, child.node.preferredWidth()) + child.margin * 2);
                cellHeight = Math.max(cellHeight,
                        preferred(child.height, child.node.preferredHeight()) + child.margin * 2);
            }
            return new Size(padding * 2 + columns * cellWidth + (columns - 1) * spacing,
                    padding * 2 + rows * cellHeight + (rows - 1) * spacing);
        }

        boolean vertical = direction == Direction.VERTICAL;
        int main = spacing * Math.max(0, children.size() - 1);
        int cross = 0;
        for (Child child : children) {
            int childMain = vertical
                    ? preferred(child.height, child.node.preferredHeight())
                    : preferred(child.width, child.node.preferredWidth());
            int childCross = vertical
                    ? preferred(child.width, child.node.preferredWidth())
                    : preferred(child.height, child.node.preferredHeight());
            main += childMain + child.margin * 2;
            cross = Math.max(cross, childCross + child.margin * 2);
        }
        return vertical
                ? new Size(cross + padding * 2, main + padding * 2)
                : new Size(main + padding * 2, cross + padding * 2);
    }

    /** Arranges all direct and nested children, doing no work when nothing has changed. */
    public void arrange() {
        if (!dirty) {
            return;
        }
        if (direction == Direction.GRID) {
            arrangeGrid();
        } else {
            arrangeLinear();
        }
        dirty = false;
    }

    private void arrangeLinear() {
        if (children.isEmpty()) {
            return;
        }
        boolean vertical = direction == Direction.VERTICAL;
        int mainExtent = Math.max(0, (vertical ? height : width) - padding * 2);
        int crossExtent = Math.max(0, (vertical ? width : height) - padding * 2);
        int[] mainSizes = allocateMainSizes(vertical, mainExtent);
        int total = spacing * Math.max(0, children.size() - 1);
        for (int i = 0; i < children.size(); i++) {
            total += mainSizes[i] + children.get(i).margin * 2;
        }
        int free = Math.max(0, mainExtent - total);
        int cursor = (vertical ? y : x) + padding + switch (justification) {
            case START, SPACE_BETWEEN -> 0;
            case CENTER -> free / 2;
            case END -> free;
        };
        int between = spacing;
        if (justification == Justification.SPACE_BETWEEN && children.size() > 1) {
            between += free / (children.size() - 1);
        }

        for (int index = 0; index < children.size(); index++) {
            Child child = children.get(index);
            cursor += child.margin;
            int mainSize = mainSizes[index];
            int crossSize = resolveCrossSize(vertical, child, crossExtent);
            int crossOffset = switch (alignment) {
                case START, STRETCH -> child.margin;
                case CENTER -> child.margin + Math.max(0, crossExtent - child.margin * 2 - crossSize) / 2;
                case END -> crossExtent - child.margin - crossSize;
            };
            int childX = vertical ? x + padding + crossOffset : cursor;
            int childY = vertical ? cursor : y + padding + crossOffset;
            int childWidth = vertical ? crossSize : mainSize;
            int childHeight = vertical ? mainSize : crossSize;
            child.node.place(childX, childY, childWidth, childHeight);
            cursor += mainSize + child.margin + between;
        }
    }

    private int[] allocateMainSizes(boolean vertical, int available) {
        int[] sizes = new int[children.size()];
        float weightTotal = 0;
        int fixedTotal = 0;
        for (int i = 0; i < children.size(); i++) {
            Child child = children.get(i);
            Dimension dimension = vertical ? child.height : child.width;
            int preferred = vertical ? child.node.preferredHeight() : child.node.preferredWidth();
            if (dimension.weight > 0) {
                sizes[i] = dimension.min;
                fixedTotal += sizes[i];
                weightTotal += dimension.weight;
            } else {
                sizes[i] = preferred(dimension, preferred);
                fixedTotal += sizes[i];
            }
            fixedTotal += child.margin * 2;
        }
        int flexAvailable = Math.max(0, available - fixedTotal - spacing * Math.max(0, children.size() - 1));
        while (flexAvailable > 0 && weightTotal > 0) {
            int[] allocations = new int[children.size()];
            int distributed = 0;
            for (int i = 0; i < children.size(); i++) {
                Child child = children.get(i);
                Dimension dimension = vertical ? child.height : child.width;
                if (dimension.weight <= 0 || sizes[i] >= dimension.max) {
                    continue;
                }
                int share = (int) (flexAvailable * dimension.weight / weightTotal);
                allocations[i] = Math.min(share, dimension.max - sizes[i]);
                distributed += allocations[i];
            }
            int remainder = flexAvailable - distributed;
            while (remainder > 0) {
                boolean allocated = false;
                for (int i = 0; i < children.size() && remainder > 0; i++) {
                    Child child = children.get(i);
                    Dimension dimension = vertical ? child.height : child.width;
                    if (dimension.weight > 0 && sizes[i] + allocations[i] < dimension.max) {
                        allocations[i]++;
                        distributed++;
                        remainder--;
                        allocated = true;
                    }
                }
                if (!allocated) {
                    break;
                }
            }
            if (distributed == 0) {
                break;
            }
            for (int i = 0; i < sizes.length; i++) {
                sizes[i] += allocations[i];
            }
            flexAvailable -= distributed;
            weightTotal = 0;
            for (int i = 0; i < children.size(); i++) {
                Child child = children.get(i);
                Dimension dimension = vertical ? child.height : child.width;
                if (dimension.weight > 0 && sizes[i] < dimension.max) {
                    weightTotal += dimension.weight;
                }
            }
        }
        return sizes;
    }

    private int resolveCrossSize(boolean vertical, Child child, int crossExtent) {
        Dimension dimension = vertical ? child.width : child.height;
        int preferred = vertical ? child.node.preferredWidth() : child.node.preferredHeight();
        int available = Math.max(0, crossExtent - child.margin * 2);
        if (dimension.weight > 0 || alignment == Alignment.STRETCH && isWrap(dimension)) {
            return clamp(available, dimension.min, dimension.max);
        }
        return clamp(preferred(dimension, preferred), dimension.min, dimension.max);
    }

    private void arrangeGrid() {
        if (children.isEmpty()) {
            return;
        }
        int rows = (children.size() + columns - 1) / columns;
        int innerWidth = Math.max(0, width - padding * 2);
        int innerHeight = Math.max(0, height - padding * 2);
        int cellWidth = Math.max(0, (innerWidth - spacing * (columns - 1)) / columns);
        int cellHeight = Math.max(0, (innerHeight - spacing * (rows - 1)) / rows);
        for (int index = 0; index < children.size(); index++) {
            Child child = children.get(index);
            int column = index % columns;
            int row = index / columns;
            int cellX = x + padding + column * (cellWidth + spacing);
            int cellY = y + padding + row * (cellHeight + spacing);
            int availableWidth = Math.max(0, cellWidth - child.margin * 2);
            int availableHeight = Math.max(0, cellHeight - child.margin * 2);
            int childWidth = child.width.weight > 0 || alignment == Alignment.STRETCH && isWrap(child.width)
                    ? clamp(availableWidth, child.width.min, child.width.max)
                    : clamp(preferred(child.width, child.node.preferredWidth()), child.width.min, child.width.max);
            int childHeight = child.height.weight > 0 || alignment == Alignment.STRETCH && isWrap(child.height)
                    ? clamp(availableHeight, child.height.min, child.height.max)
                    : clamp(preferred(child.height, child.node.preferredHeight()), child.height.min, child.height.max);
            int childX = cellX + child.margin + alignOffset(availableWidth, childWidth);
            int childY = cellY + child.margin + alignOffset(availableHeight, childHeight);
            child.node.place(childX, childY, childWidth, childHeight);
        }
    }

    private int alignOffset(int available, int size) {
        return switch (alignment) {
            case START, STRETCH -> 0;
            case CENTER -> Math.max(0, available - size) / 2;
            case END -> Math.max(0, available - size);
        };
    }

    private static int preferred(Dimension dimension, int measured) {
        return clamp(dimension.weight > 0 ? dimension.min : measured, dimension.min, dimension.max);
    }

    private static boolean isWrap(Dimension dimension) {
        return dimension.weight == 0 && dimension.min == 0 && dimension.max == Integer.MAX_VALUE;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }

    private boolean contains(FranklyLayoutContainer target) {
        for (Child child : children) {
            if (child.node instanceof ContainerNode nested
                    && (nested.container == target || nested.container.contains(target))) {
                return true;
            }
        }
        return false;
    }

    public enum Alignment {
        START, CENTER, END, STRETCH
    }

    public enum Justification {
        START, CENTER, END, SPACE_BETWEEN
    }

    private enum Direction {
        HORIZONTAL, VERTICAL, GRID
    }

    public static final class Dimension {
        private final int min;
        private final int max;
        private final float weight;

        private Dimension(int min, int max, float weight) {
            if (min < 0 || max < min || !Float.isFinite(weight) || weight < 0) {
                throw new IllegalArgumentException("Invalid layout dimension constraints");
            }
            this.min = min;
            this.max = max;
            this.weight = weight;
        }

        public static Dimension fixed(int size) {
            return new Dimension(size, size, 0);
        }

        public static Dimension wrap() {
            return new Dimension(0, Integer.MAX_VALUE, 0);
        }

        public static Dimension fill() {
            return flex(1, 0, Integer.MAX_VALUE);
        }

        public static Dimension flex(float weight, int min, int max) {
            if (weight <= 0) {
                throw new IllegalArgumentException("Flex weight must be positive");
            }
            return new Dimension(min, max, weight);
        }
    }

    public record Size(int width, int height) {
    }

    private record Child(Node node, Dimension width, Dimension height, int margin) {
        private Child {
            Objects.requireNonNull(node, "node");
            Objects.requireNonNull(width, "width");
            Objects.requireNonNull(height, "height");
            if (margin < 0) {
                throw new IllegalArgumentException("Child margin cannot be negative");
            }
        }
    }

    private interface Node {
        int preferredWidth();

        int preferredHeight();

        void place(int x, int y, int width, int height);
    }

    private record WidgetNode(AbstractWidget widget) implements Node {
        @Override
        public int preferredWidth() {
            return widget.getWidth();
        }

        @Override
        public int preferredHeight() {
            return widget.getHeight();
        }

        @Override
        public void place(int x, int y, int width, int height) {
            widget.setSize(width, height);
            widget.setX(x);
            widget.setY(y);
        }
    }

    private record ContainerNode(FranklyLayoutContainer container) implements Node {
        @Override
        public int preferredWidth() {
            return container.measure().width();
        }

        @Override
        public int preferredHeight() {
            return container.measure().height();
        }

        @Override
        public void place(int x, int y, int width, int height) {
            container.setBounds(x, y, width, height).arrange();
        }
    }
}
