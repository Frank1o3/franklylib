package com.frank1o3.franklylib.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class FranklyLayoutContainerTest {

    @Test
    public void horizontalLayoutDistributesFlexibleWidthAndSpacing() {
        TestWidget first = new TestWidget(40, 20);
        TestWidget second = new TestWidget(10, 20);
        TestWidget third = new TestWidget(10, 20);
        FranklyLayoutContainer layout = FranklyLayoutContainer.horizontal(10, 5, 300, 30)
                .padding(5)
                .spacing(10)
                .add(first, FranklyLayoutContainer.Dimension.fixed(40), FranklyLayoutContainer.Dimension.fill())
                .add(second, FranklyLayoutContainer.Dimension.flex(1, 0, 300),
                        FranklyLayoutContainer.Dimension.fill())
                .add(third, FranklyLayoutContainer.Dimension.flex(2, 0, 300),
                        FranklyLayoutContainer.Dimension.fill());

        layout.arrange();

        assertEquals(15, first.getX());
        assertEquals(40, first.getWidth());
        assertEquals(65, second.getX());
        assertEquals(77, second.getWidth());
        assertEquals(152, third.getX());
        assertEquals(153, third.getWidth());
    }

    @Test
    public void gridPlacesItemsIntoRowsAndColumns() {
        TestWidget first = new TestWidget(20, 10);
        TestWidget second = new TestWidget(20, 10);
        TestWidget third = new TestWidget(20, 10);
        FranklyLayoutContainer layout = FranklyLayoutContainer.grid(0, 0, 210, 110, 2)
                .spacing(10)
                .add(first)
                .add(second)
                .add(third);

        layout.arrange();

        assertEquals(0, first.getX());
        assertEquals(110, second.getX());
        assertEquals(0, third.getX());
        assertEquals(60, third.getY());
    }

    @Test
    public void nestedLayoutsArrangeTheirOwnChildren() {
        TestWidget nested = new TestWidget(10, 10);
        FranklyLayoutContainer column = FranklyLayoutContainer.vertical(0, 0, 10, 10)
                .add(nested, FranklyLayoutContainer.Dimension.fill(), FranklyLayoutContainer.Dimension.fill());
        FranklyLayoutContainer parent = FranklyLayoutContainer.horizontal(0, 0, 120, 40)
                .add(column, FranklyLayoutContainer.Dimension.fill(), FranklyLayoutContainer.Dimension.fill());

        parent.arrange();

        assertEquals(120, nested.getWidth());
        assertEquals(40, nested.getHeight());
    }

    @Test
    public void stretchAlignmentPreservesExplicitFixedDimensions() {
        TestWidget widget = new TestWidget(12, 8);
        FranklyLayoutContainer layout = FranklyLayoutContainer.vertical(0, 0, 100, 100)
                .add(widget, FranklyLayoutContainer.Dimension.fixed(30),
                        FranklyLayoutContainer.Dimension.fixed(18));

        layout.arrange();

        assertEquals(30, widget.getWidth());
        assertEquals(18, widget.getHeight());
    }

    @Test
    public void rejectsRecursiveContainerNesting() {
        FranklyLayoutContainer parent = FranklyLayoutContainer.vertical(0, 0, 100, 100);
        FranklyLayoutContainer child = FranklyLayoutContainer.vertical(0, 0, 10, 10);
        parent.add(child, FranklyLayoutContainer.Dimension.fill(), FranklyLayoutContainer.Dimension.fill());

        assertThrows(IllegalArgumentException.class,
                () -> child.add(parent, FranklyLayoutContainer.Dimension.fill(),
                        FranklyLayoutContainer.Dimension.fill()));
    }

    @Test
    public void nestedInvalidationPropagatesToParent() {
        TestWidget widget = new TestWidget(10, 10);
        FranklyLayoutContainer child = FranklyLayoutContainer.horizontal(0, 0, 10, 10)
                .alignItems(FranklyLayoutContainer.Alignment.START)
                .add(widget);
        FranklyLayoutContainer parent = FranklyLayoutContainer.vertical(0, 0, 100, 50)
                .alignItems(FranklyLayoutContainer.Alignment.START)
                .add(child, FranklyLayoutContainer.Dimension.wrap(), FranklyLayoutContainer.Dimension.fill());

        parent.arrange();
        widget.setSize(30, 15);
        child.invalidate();
        parent.arrange();

        assertEquals(30, widget.getWidth());
        assertEquals(15, widget.getHeight());
    }

    @Test
    public void flexRespectsMaximumAndRedistributesRemainingSpace() {
        TestWidget first = new TestWidget(10, 10);
        TestWidget second = new TestWidget(10, 10);
        FranklyLayoutContainer layout = FranklyLayoutContainer.horizontal(0, 0, 200, 20)
                .spacing(0)
                .add(first, FranklyLayoutContainer.Dimension.flex(1, 0, 50),
                        FranklyLayoutContainer.Dimension.fill())
                .add(second, FranklyLayoutContainer.Dimension.flex(1, 0, 200),
                        FranklyLayoutContainer.Dimension.fill());

        layout.arrange();

        assertEquals(50, first.getWidth());
        assertEquals(150, second.getWidth());
        assertEquals(50, second.getX());
    }

    @Test
    public void measureIncludesPaddingSpacingAndChildMargins() {
        FranklyLayoutContainer layout = FranklyLayoutContainer.vertical(0, 0, 0, 0)
                .padding(3)
                .spacing(4)
                .alignItems(FranklyLayoutContainer.Alignment.START)
                .add(new TestWidget(20, 10), FranklyLayoutContainer.Dimension.wrap(),
                        FranklyLayoutContainer.Dimension.wrap(), 1)
                .add(new TestWidget(30, 15), FranklyLayoutContainer.Dimension.wrap(),
                        FranklyLayoutContainer.Dimension.wrap(), 2);

        assertEquals(new FranklyLayoutContainer.Size(40, 41), layout.measure());
    }

    private static final class TestWidget extends AbstractWidget {

        private TestWidget(int width, int height) {
            super(0, 0, width, height, Component.empty());
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
        }
    }
}
