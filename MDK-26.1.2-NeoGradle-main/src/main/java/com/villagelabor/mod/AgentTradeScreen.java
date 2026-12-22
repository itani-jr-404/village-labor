package com.villagelabor.mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * The Agent's trade screen: the vanilla villager trading UI (same texture, slots,
 * arrow, scrollbar, purchase mechanics via the untouched {@link MerchantMenu}) with
 * one change — the left offer list is grouped into collapsible category rows
 * (▶/▼ Spawn Eggs / Blocks / Tools, all always unlocked). Clicking a header toggles
 * it; clicking an offer selects the trade exactly like vanilla. Categories are
 * derived client-side from the offer's result item (spawn egg / block / other).
 *
 * Adapted from net.minecraft.client.gui.screens.inventory.MerchantScreen; the
 * progress bar, out-of-stock and discount rendering are omitted (the Agent has
 * infinite stock, no XP, and fixed prices). Swapped in for the Agent only via
 * {@link AgentTradeMarkerPayload} + ScreenEvent.Opening in {@link VillageLaborClient}.
 */
public class AgentTradeScreen extends AbstractContainerScreen<MerchantMenu> {

    private static final Identifier SCROLLER_SPRITE = Identifier.withDefaultNamespace("container/villager/scroller");
    private static final Identifier SCROLLER_DISABLED_SPRITE = Identifier.withDefaultNamespace("container/villager/scroller_disabled");
    private static final Identifier TRADE_ARROW_SPRITE = Identifier.withDefaultNamespace("container/villager/trade_arrow");
    private static final Identifier VILLAGER_LOCATION = Identifier.withDefaultNamespace("textures/gui/container/villager.png");
    private static final Component TRADES_LABEL = Component.translatable("merchant.trades");

    private static final int NUMBER_OF_ROW_BUTTONS = 7;
    private static final int ROW_BUTTON_HEIGHT = 20;
    private static final int LABEL_COLOR = -12566464; // vanilla dark label gray
    private static final int HEADER_COLOR = -1; // white — headers sit on the dark button texture

    /** One visible list row: either a category header or a real offer (by offers index). */
    private record Row(AgentEntity.Category header, int offerIndex) {
        boolean isHeader() { return header != null; }
    }

    private final EnumSet<AgentEntity.Category> expandedCategories = EnumSet.noneOf(AgentEntity.Category.class);
    private final List<Row> rows = new ArrayList<>();
    private int cachedOfferCount = -1; // offers arrive async after the screen opens — rebuild on change

    private final RowButton[] rowButtons = new RowButton[NUMBER_OF_ROW_BUTTONS];
    private int selectedOfferIndex = -1; // index into menu.getOffers(); -1 = nothing selected yet
    private int scrollOff;
    private boolean isDragging;

    public AgentTradeScreen(MerchantMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 276, 166);
        this.inventoryLabelX = 107;
    }

    private static AgentEntity.Category categoryOf(MerchantOffer offer) {
        var item = offer.getResult().getItem();
        if (item instanceof SpawnEggItem) return AgentEntity.Category.SPAWN_EGGS;
        if (item instanceof BlockItem) return AgentEntity.Category.BLOCKS;
        return AgentEntity.Category.TOOLS;
    }

    private void rebuildRows() {
        MerchantOffers offers = this.menu.getOffers();
        cachedOfferCount = offers.size();
        rows.clear();
        for (AgentEntity.Category cat : AgentEntity.Category.values()) {
            boolean hasAny = false;
            for (MerchantOffer offer : offers) {
                if (categoryOf(offer) == cat) { hasAny = true; break; }
            }
            if (!hasAny) continue;
            rows.add(new Row(cat, -1));
            if (expandedCategories.contains(cat)) {
                for (int i = 0; i < offers.size(); i++) {
                    if (categoryOf(offers.get(i)) == cat) rows.add(new Row(null, i));
                }
            }
        }
        scrollOff = Mth.clamp(scrollOff, 0, Math.max(0, rows.size() - NUMBER_OF_ROW_BUTTONS));
    }

    @Override
    protected void init() {
        super.init();
        int xo = (this.width - this.imageWidth) / 2;
        int yo = (this.height - this.imageHeight) / 2;
        int buttonY = yo + 16 + 2;

        for (int i = 0; i < NUMBER_OF_ROW_BUTTONS; i++) {
            this.rowButtons[i] = this.addRenderableWidget(new RowButton(xo + 5, buttonY, i, button -> {
                if (button instanceof RowButton rowButton) {
                    int rowIndex = rowButton.getIndex() + this.scrollOff;
                    if (rowIndex >= this.rows.size()) return;
                    Row row = this.rows.get(rowIndex);
                    if (row.isHeader()) {
                        if (!this.expandedCategories.remove(row.header())) {
                            this.expandedCategories.add(row.header());
                        }
                        this.rebuildRows();
                    } else {
                        this.selectedOfferIndex = row.offerIndex();
                        this.menu.setSelectionHint(this.selectedOfferIndex);
                        this.menu.tryMoveItems(this.selectedOfferIndex);
                        this.minecraft.getConnection().send(new ServerboundSelectTradePacket(this.selectedOfferIndex));
                    }
                }
            }));
            buttonY += ROW_BUTTON_HEIGHT;
        }
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor graphics, int xm, int ym) {
        // No level suffix — the Agent has showProgressBar() == false, like the Wandering Trader
        graphics.text(this.font, this.title, 49 + this.imageWidth / 2 - this.font.width(this.title) / 2, 6, LABEL_COLOR, false);
        graphics.text(this.font, this.playerInventoryTitle, this.inventoryLabelX, this.inventoryLabelY, LABEL_COLOR, false);
        int textWidth = this.font.width(TRADES_LABEL);
        graphics.text(this.font, TRADES_LABEL, 5 - textWidth / 2 + 48, 6, LABEL_COLOR, false);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractBackground(graphics, mouseX, mouseY, a);
        int xo = (this.width - this.imageWidth) / 2;
        int yo = (this.height - this.imageHeight) / 2;
        graphics.blit(RenderPipelines.GUI_TEXTURED, VILLAGER_LOCATION, xo, yo, 0.0F, 0.0F, this.imageWidth, this.imageHeight, 512, 256);
        // No out-of-stock overlay — Agent trades never run out
    }

    private void extractScroller(GuiGraphicsExtractor graphics, int xo, int yo) {
        int steps = this.rows.size() + 1 - NUMBER_OF_ROW_BUTTONS;
        if (steps > 1) {
            int leftOver = 139 - (27 + (steps - 1) * 139 / steps);
            int stepHeight = 1 + leftOver / steps + 139 / steps;
            int scrollerYOff = Math.min(113, this.scrollOff * stepHeight);
            if (this.scrollOff == steps - 1) {
                scrollerYOff = 113;
            }
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SCROLLER_SPRITE, xo + 94, yo + 18 + scrollerYOff, 6, 27);
        } else {
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SCROLLER_DISABLED_SPRITE, xo + 94, yo + 18, 6, 27);
        }
    }

    @Override
    public void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractContents(graphics, mouseX, mouseY, a);

        MerchantOffers offers = this.menu.getOffers();
        if (offers.size() != cachedOfferCount) {
            rebuildRows();
        }
        if (rows.isEmpty()) return;

        int xo = (this.width - this.imageWidth) / 2;
        int yo = (this.height - this.imageHeight) / 2;
        this.extractScroller(graphics, xo, yo);

        int rowY = yo + 16 + 1;
        for (int i = 0; i < NUMBER_OF_ROW_BUTTONS; i++) {
            int rowIndex = i + this.scrollOff;
            if (rowIndex >= rows.size()) break;
            Row row = rows.get(rowIndex);

            if (row.isHeader()) {
                boolean open = expandedCategories.contains(row.header());
                String label = (open ? "▼ " : "▶ ") + row.header().label();
                int buttonCentreX = xo + 5 + 44;
                graphics.text(this.font, label, buttonCentreX - this.font.width(label) / 2, rowY + 7, HEADER_COLOR, true);
            } else {
                MerchantOffer offer = offers.get(row.offerIndex());
                ItemStack costA = offer.getCostA();
                ItemStack result = offer.getResult();
                int decorHeight = rowY + 2;
                graphics.fakeItem(costA, xo + 5 + 5, decorHeight);
                graphics.itemDecorations(this.font, costA, xo + 5 + 5, decorHeight);
                graphics.blitSprite(RenderPipelines.GUI_TEXTURED, TRADE_ARROW_SPRITE, xo + 5 + 35 + 20, decorHeight + 3, 10, 9);
                graphics.fakeItem(result, xo + 5 + 68, decorHeight);
                graphics.itemDecorations(this.font, result, xo + 5 + 68, decorHeight);
            }
            rowY += ROW_BUTTON_HEIGHT;
        }

        for (RowButton button : this.rowButtons) {
            if (button.isHoveredOrFocused()) {
                button.extractToolTip(graphics, mouseX, mouseY);
            }
            button.visible = button.index + this.scrollOff < this.rows.size();
        }
    }

    private boolean canScroll() {
        return this.rows.size() > NUMBER_OF_ROW_BUTTONS;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (super.mouseScrolled(x, y, scrollX, scrollY)) {
            return true;
        }
        if (this.canScroll()) {
            int maxScrollOff = this.rows.size() - NUMBER_OF_ROW_BUTTONS;
            this.scrollOff = Mth.clamp((int)(this.scrollOff - scrollY), 0, maxScrollOff);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (this.isDragging) {
            int fullScrollTopPos = this.topPos + 18;
            int fullScrollBottomPos = fullScrollTopPos + 139;
            int maxScrollOff = this.rows.size() - NUMBER_OF_ROW_BUTTONS;
            float scrolling = ((float)event.y() - fullScrollTopPos - 13.5F) / (fullScrollBottomPos - fullScrollTopPos - 27.0F);
            scrolling = scrolling * maxScrollOff + 0.5F;
            this.scrollOff = Mth.clamp((int)scrolling, 0, maxScrollOff);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int xo = (this.width - this.imageWidth) / 2;
        int yo = (this.height - this.imageHeight) / 2;
        if (this.canScroll()
                && event.x() > xo + 94
                && event.x() < xo + 94 + 6
                && event.y() > yo + 18
                && event.y() <= yo + 18 + 139 + 1) {
            this.isDragging = true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.isDragging = false;
        return super.mouseReleased(event);
    }

    private class RowButton extends Button.Plain {
        final int index;

        RowButton(int x, int y, int index, Button.OnPress onPress) {
            super(x, y, 88, ROW_BUTTON_HEIGHT, CommonComponents.EMPTY, onPress, DEFAULT_NARRATION);
            this.index = index;
            this.visible = false;
        }

        public int getIndex() {
            return this.index;
        }

        public void extractToolTip(GuiGraphicsExtractor graphics, int xm, int ym) {
            int rowIndex = this.index + AgentTradeScreen.this.scrollOff;
            if (!this.isHovered || rowIndex >= AgentTradeScreen.this.rows.size()) return;
            Row row = AgentTradeScreen.this.rows.get(rowIndex);
            if (row.isHeader()) return; // headers explain themselves
            MerchantOffer offer = AgentTradeScreen.this.menu.getOffers().get(row.offerIndex());
            if (xm < this.getX() + 20) {
                graphics.setTooltipForNextFrame(AgentTradeScreen.this.font, offer.getCostA(), xm, ym);
            } else if (xm > this.getX() + 65) {
                graphics.setTooltipForNextFrame(AgentTradeScreen.this.font, offer.getResult(), xm, ym);
            }
        }
    }
}
