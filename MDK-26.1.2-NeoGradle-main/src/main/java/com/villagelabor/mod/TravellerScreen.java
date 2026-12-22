package com.villagelabor.mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class TravellerScreen extends Screen {

    // ── Panel geometry ─────────────────────────────────────────────────────────
    private static final int PANEL_W = 250;
    private static final int PANEL_H = 220;

    private static final int COL_BG_OUTER = 0xC8101010;
    private static final int COL_BG_PANEL = 0xFF1D1D1D;
    private static final int COL_BORDER   = 0xFF555555;
    private static final int COL_BORDER2  = 0xFF888888;
    private static final int COL_TITLE    = 0xFFFFD700;
    private static final int COL_SECTION  = 0xFF88CCFF;
    private static final int COL_EMPTY    = 0xFF888888;
    private static final int COL_DIVIDER  = 0xFF444444;
    private static final int COL_DEAD     = 0xFF888888;

    private enum View { MAIN, WAYPOINTS, ADD, REMOVE, LOCATE }

    // ── Shared layout row types used in WAYPOINTS and REMOVE views ─────────────
    private enum RowKind { SECTION_HEADER, TRAVELLER_ENTRY, WAYPOINT_ENTRY }

    private record DisplayRow(
            RowKind kind,
            String label,
            BlockPos pos,
            String travellerUuidStr, // non-null for TRAVELLER_ENTRY
            int globalIndex,          // index into combined list (for REMOVE); Y coord for SECTION_HEADER
            boolean isDead
    ) {}

    private final OpenTravellerGuiPayload.Mode mode;
    private final BlockPos npcPos;
    private final UUID travellerUuid;
    private final boolean playerHasToken;
    private final List<TravellerWaypointData.NamedWaypoint> waypoints;
    private final List<TravellerWaypointData.RegisteredTraveller> travellers;
    private final List<OpenTravellerGuiPayload.LiveTraveller> liveTravellers;

    private View currentView = View.MAIN;
    private EditBox nameInput;

    // Layout cache — recomputed in buildWidgets, consumed by extractRenderState
    private List<DisplayRow> cachedLayout = new ArrayList<>();
    private int cachedScrollOffset = 0;

    private int scrollOffset = 0;
    private static final int ITEM_H = 20;
    private static final int HDR_H  = 16;
    private static final int MAX_VISIBLE = 6;

    public TravellerScreen(OpenTravellerGuiPayload.Mode mode, BlockPos npcPos,
                           UUID travellerUuid, boolean playerHasToken,
                           List<TravellerWaypointData.NamedWaypoint> waypoints,
                           List<TravellerWaypointData.RegisteredTraveller> travellers,
                           List<OpenTravellerGuiPayload.LiveTraveller> liveTravellers) {
        super(Component.literal("Traveller's Map"));
        this.mode = mode;
        this.npcPos = npcPos;
        this.travellerUuid = travellerUuid;
        this.playerHasToken = playerHasToken;
        this.waypoints = new ArrayList<>(waypoints);
        this.travellers = new ArrayList<>(travellers);
        this.liveTravellers = new ArrayList<>(liveTravellers);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    private int panelX() { return width / 2 - PANEL_W / 2; }
    private int panelY() { return height / 2 - PANEL_H / 2; }
    private int contentY() { return panelY() + 36; }

    // ── Build full data list (headers + entries) for WAYPOINTS / REMOVE ────────
    private List<DisplayRow> buildFullRows() {
        List<DisplayRow> rows = new ArrayList<>();
        if (!travellers.isEmpty()) {
            rows.add(new DisplayRow(RowKind.SECTION_HEADER, "Travellers", null, null, -1, false));
            int idx = 0;
            for (var tv : travellers) {
                boolean isLive = !tv.uuid().equals(TravellerWaypointData.RegisteredTraveller.NIL_UUID);
                BlockPos displayPos = tv.pos();
                if (isLive) {
                    for (var lt : liveTravellers) {
                        if (lt.uuid().equals(tv.uuid())) {
                            displayPos = lt.pos();
                            break;
                        }
                    }
                }
                rows.add(new DisplayRow(RowKind.TRAVELLER_ENTRY,
                        tv.label(), displayPos,
                        isLive ? tv.uuid().toString() : null,
                        idx++, tv.isDead()));
            }
        }
        if (!waypoints.isEmpty()) {
            rows.add(new DisplayRow(RowKind.SECTION_HEADER, "Waypoints", null, null, -1, false));
            int idx = travellers.size();
            for (var wp : waypoints) {
                rows.add(new DisplayRow(RowKind.WAYPOINT_ENTRY, wp.name(), wp.pos(), null, idx++, false));
            }
        }
        return rows;
    }

    private int entryCount() { return travellers.size() + waypoints.size(); }

    @Override
    protected void init() {
        super.init();
        scrollOffset = 0;
        buildWidgets();
    }

    private void buildWidgets() {
        clearWidgets();
        cachedLayout.clear();
        cachedScrollOffset = scrollOffset;

        int px = panelX(), py = panelY();
        int cx = px + PANEL_W / 2;
        int bw = 200, bh = 20, gap = 4;

        switch (currentView) {
            case MAIN      -> buildMainWidgets(px, py, cx, bw, bh, gap);
            case WAYPOINTS -> buildListWidgets(px, py, cx, false);
            case ADD       -> buildAddWidgets(px, py, cx);
            case REMOVE    -> buildListWidgets(px, py, cx, true);
            case LOCATE    -> buildLocateWidgets(px, py, cx);
        }
    }

    private void buildMainWidgets(int px, int py, int cx, int bw, int bh, int gap) {
        boolean hasRealUuid = !travellerUuid.equals(TravellerWaypointData.RegisteredTraveller.NIL_UUID);
        boolean showBuyToken = mode == OpenTravellerGuiPayload.Mode.NPC && hasRealUuid && !playerHasToken;
        boolean showRegister = mode == OpenTravellerGuiPayload.Mode.NPC && hasRealUuid;

        // Fixed top padding of 8px — no centering algorithm (centering pushes buttons too far down)
        int startY = contentY() + 8;
        int y = startY;

        if (showBuyToken) {
            addRenderableWidget(Button.builder(
                    Component.literal("§a★ Buy Token (1 emerald)"),
                    b -> {
                        ClientPacketDistributor.sendToServer(new TravellerActionPayload(
                                TravellerActionPayload.ActionType.BUY_TOKEN, "", BlockPos.ZERO, 0));
                        onClose();
                    }
            ).bounds(cx - bw / 2, y, bw, bh).build());
            y += bh + gap;
        }

        addRenderableWidget(Button.builder(Component.literal("View Waypoints"),
                b -> { currentView = View.WAYPOINTS; scrollOffset = 0; buildWidgets(); }
        ).bounds(cx - bw / 2, y, bw, bh).build());
        y += bh + gap;

        addRenderableWidget(Button.builder(Component.literal("Add Current Location"),
                b -> { currentView = View.ADD; buildWidgets(); }
        ).bounds(cx - bw / 2, y, bw, bh).build());
        y += bh + gap;

        addRenderableWidget(Button.builder(Component.literal("Remove a Waypoint"),
                b -> { currentView = View.REMOVE; scrollOffset = 0; buildWidgets(); }
        ).bounds(cx - bw / 2, y, bw, bh).build());
        y += bh + gap;

        addRenderableWidget(Button.builder(Component.literal("Locate Travellers"),
                b -> { currentView = View.LOCATE; buildWidgets(); }
        ).bounds(cx - bw / 2, y, bw, bh).build());
        y += bh + gap;

        if (showRegister) {
            addRenderableWidget(Button.builder(
                    Component.literal("★ Register This Traveller"),
                    b -> {
                        ClientPacketDistributor.sendToServer(new TravellerActionPayload(
                                TravellerActionPayload.ActionType.REGISTER_TRAVELLER,
                                travellerUuid.toString(), npcPos, 0));
                        onClose();
                    }
            ).bounds(cx - bw / 2, y, bw, bh).build());
        }
    }

    private void buildListWidgets(int px, int py, int cx, boolean isRemove) {
        addRenderableWidget(Button.builder(Component.literal("◀ Back"),
                b -> { currentView = View.MAIN; scrollOffset = 0; buildWidgets(); }
        ).bounds(px + 6, py + 6, 52, 18).build());

        List<DisplayRow> allRows = buildFullRows();
        if (allRows.isEmpty()) return;

        int entryY = contentY() + 2;
        int rowBw = 210, rowBh = 18;
        int visibleEntries = 0;
        int skippedEntries = 0;
        String pendingHeader = null;

        for (DisplayRow row : allRows) {
            if (row.kind() == RowKind.SECTION_HEADER) {
                pendingHeader = row.label();
                continue;
            }
            if (skippedEntries < scrollOffset) { skippedEntries++; continue; }
            if (visibleEntries >= MAX_VISIBLE) break;

            // Flush pending header
            if (pendingHeader != null) {
                cachedLayout.add(new DisplayRow(RowKind.SECTION_HEADER, pendingHeader, null, null, entryY, false));
                entryY += HDR_H;
                pendingHeader = null;
            }

            final DisplayRow entry = row;
            final int entryFinalY = entryY;

            cachedLayout.add(new DisplayRow(entry.kind(), entry.label(), entry.pos(),
                    entry.travellerUuidStr(), entryY, entry.isDead()));

            if (!isRemove) {
                // Dead travellers show greyed-out with DIED marker; still allow teleport to last pos
                String prefix = entry.isDead()
                        ? "§8✕ [DIED] §7"
                        : (entry.kind() == RowKind.TRAVELLER_ENTRY ? "§e► §f" : "§b► §f");
                // For Traveller entries, rebuild the "(at x, z)" suffix from the live displayPos
                // rather than the baked-in label string (which only reflects the registration position).
                String displayLabel = entry.label();
                if (entry.kind() == RowKind.TRAVELLER_ENTRY && entry.pos() != null) {
                    int parenIdx = displayLabel.lastIndexOf(" (at ");
                    String baseName = parenIdx >= 0 ? displayLabel.substring(0, parenIdx) : displayLabel;
                    displayLabel = baseName + " (at " + entry.pos().getX() + ", " + entry.pos().getZ() + ")";
                }
                addRenderableWidget(Button.builder(
                        Component.literal(prefix + displayLabel),
                        b -> sendTeleport(entry)
                ).bounds(cx - rowBw / 2, entryFinalY, rowBw, rowBh).build());
            } else {
                // Same live-coordinate rebuild as the non-remove path — don't show baked registration coords
                String removeLabel = entry.label();
                if (entry.kind() == RowKind.TRAVELLER_ENTRY && entry.pos() != null) {
                    int parenIdx = removeLabel.lastIndexOf(" (at ");
                    String baseName = parenIdx >= 0 ? removeLabel.substring(0, parenIdx) : removeLabel;
                    removeLabel = baseName + " (at " + entry.pos().getX() + ", " + entry.pos().getZ() + ")";
                }
                addRenderableWidget(Button.builder(
                        Component.literal("§c[x] §f" + removeLabel),
                        b -> {
                            ClientPacketDistributor.sendToServer(new TravellerActionPayload(
                                    TravellerActionPayload.ActionType.REMOVE_WAYPOINT,
                                    "", BlockPos.ZERO, entry.globalIndex()));
                            onClose();
                        }
                ).bounds(cx - rowBw / 2, entryFinalY, rowBw, rowBh).build());
            }

            entryY += ITEM_H;
            visibleEntries++;
        }

        if (scrollOffset > 0) {
            addRenderableWidget(Button.builder(Component.literal("▲"),
                    b -> { scrollOffset = Math.max(0, scrollOffset - 1); buildWidgets(); }
            ).bounds(px + PANEL_W - 22, contentY(), 16, 14).build());
        }
        if (scrollOffset + visibleEntries < entryCount()) {
            addRenderableWidget(Button.builder(Component.literal("▼"),
                    b -> { scrollOffset++; buildWidgets(); }
            ).bounds(px + PANEL_W - 22, py + PANEL_H - 26, 16, 14).build());
        }
    }

    private void buildAddWidgets(int px, int py, int cx) {
        addRenderableWidget(Button.builder(Component.literal("◀ Back"),
                b -> { currentView = View.MAIN; scrollOffset = 0; buildWidgets(); }
        ).bounds(px + 6, py + 6, 52, 18).build());

        int midY = contentY() + 36;
        nameInput = new EditBox(font, cx - 90, midY, 180, 20, Component.literal("Name"));
        nameInput.setHint(Component.literal("Enter a name..."));
        nameInput.setMaxLength(40);
        addRenderableWidget(nameInput);
        setFocused(nameInput);

        addRenderableWidget(Button.builder(Component.literal("§aSave Location"), b -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) return;
            BlockPos playerPos = mc.player.blockPosition();
            ClientPacketDistributor.sendToServer(new TravellerActionPayload(
                    TravellerActionPayload.ActionType.ADD_WAYPOINT, nameInput.getValue(), playerPos, 0));
            onClose();
        }).bounds(cx - 50, midY + 26, 100, 20).build());
    }

    private void buildLocateWidgets(int px, int py, int cx) {
        addRenderableWidget(Button.builder(Component.literal("◀ Back"),
                b -> { currentView = View.MAIN; buildWidgets(); }
        ).bounds(px + 6, py + 6, 52, 18).build());
        // Traveller entries are drawn as text in extractRenderState — no interactive widgets needed
    }

    // ── Teleport actions ───────────────────────────────────────────────────────
    private void sendTeleport(DisplayRow entry) {
        if (entry.kind() == RowKind.TRAVELLER_ENTRY && entry.travellerUuidStr() != null) {
            ClientPacketDistributor.sendToServer(new TravellerActionPayload(
                    TravellerActionPayload.ActionType.TELEPORT_TO_TRAVELLER,
                    entry.travellerUuidStr(), BlockPos.ZERO, 0));
        } else {
            // Look up the waypoint's dimension so the server can reject cross-dimension teleports
            String dimension = "";
            for (var wp : waypoints) {
                if (wp.pos().equals(entry.pos())) {
                    dimension = wp.dimension() != null ? wp.dimension() : "";
                    break;
                }
            }
            ClientPacketDistributor.sendToServer(new TravellerActionPayload(
                    TravellerActionPayload.ActionType.TELEPORT, dimension, entry.pos(), 0));
        }
        onClose();
    }

    // ── Rendering ─────────────────────────────────────────────────────────────
    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        extractTransparentBackground(g);

        int px = panelX(), py = panelY();

        // Shadow + panel body
        g.fill(px - 2, py - 2, px + PANEL_W + 2, py + PANEL_H + 2, COL_BG_OUTER);
        g.fill(px, py, px + PANEL_W, py + PANEL_H, COL_BG_PANEL);
        // Two-tone border (dark outer, white inner highlight — vanilla bevel style)
        g.outline(px, py, PANEL_W, PANEL_H, COL_BORDER);
        g.outline(px + 1, py + 1, PANEL_W - 2, PANEL_H - 2, COL_BORDER2);
        // Title separator
        g.fill(px + 2, py + 28, px + PANEL_W - 2, py + 29, COL_BORDER);

        // Title — when opened via Token (NIL UUID), show "Traveller's Token" not "The Traveller"
        boolean isNilUuid = travellerUuid.equals(TravellerWaypointData.RegisteredTraveller.NIL_UUID);
        String titleStr = switch (currentView) {
            case MAIN      -> (isNilUuid ? "Traveller's Token" : "The Traveller");
            case WAYPOINTS -> "Waypoints";
            case ADD       -> "Add Location";
            case REMOVE    -> "Remove Waypoint";
            case LOCATE    -> "Locate Travellers";
        };
        g.centeredText(font, "§l" + titleStr, px + PANEL_W / 2, py + 10, COL_TITLE);

        // View-specific content
        switch (currentView) {
            case WAYPOINTS, REMOVE -> {
                if (entryCount() == 0) {
                    g.centeredText(font, "§7No waypoints saved yet.",
                            px + PANEL_W / 2, contentY() + 20, COL_EMPTY);
                    g.centeredText(font, "§7Use 'Add Current Location' to save one.",
                            px + PANEL_W / 2, contentY() + 34, COL_EMPTY);
                } else {
                    // Draw section headers from cached layout (Y stored in globalIndex field)
                    for (DisplayRow row : cachedLayout) {
                        if (row.kind() != RowKind.SECTION_HEADER) continue;
                        int hdrY = row.globalIndex();
                        g.text(font, "§b§l" + row.label(), px + 18, hdrY + 2, COL_SECTION);
                        g.fill(px + 2, hdrY + 13, px + PANEL_W - 2, hdrY + 14, COL_DIVIDER);
                    }
                }
            }
            case ADD -> {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    BlockPos p = mc.player.blockPosition();
                    g.centeredText(font, "§7Current position: " + p.getX() + ", " + p.getY() + ", " + p.getZ(),
                            px + PANEL_W / 2, contentY() + 14, COL_EMPTY);
                }
                g.centeredText(font, "§7Enter a name for this location:",
                        px + PANEL_W / 2, contentY() + 26, 0xFFCCCCCC);
            }
            case LOCATE -> {
                int textY = contentY() + 4;
                if (liveTravellers.isEmpty()) {
                    g.centeredText(font, "§7No Travellers in render distance.",
                            px + PANEL_W / 2, textY + 16, COL_EMPTY);
                    g.centeredText(font, "§7(Walk closer to find them.)",
                            px + PANEL_W / 2, textY + 30, COL_EMPTY);
                } else {
                    g.text(font, "§b§lIn render: §f" + liveTravellers.size(), px + 14, textY, COL_SECTION);
                    textY += 14;
                    for (var lt : liveTravellers) {
                        if (textY + 22 > py + PANEL_H - 8) break; // overflow guard
                        g.text(font, "§e★ §f" + lt.name(), px + 18, textY, 0xFFFFFFFF);
                        g.text(font, "§8X: " + lt.pos().getX() + "  Z: " + lt.pos().getZ(),
                                px + 26, textY + 11, COL_EMPTY);
                        textY += 23;
                    }
                }
            }
            case MAIN -> {} // buttons handle all drawing in MAIN
        }

        super.extractRenderState(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void removed() {
        super.removed();
        // Release the Traveller's movement freeze the instant the player exits the GUI.
        // NIL_UUID means the screen was opened via Token (no NPC cooldown was set).
        if (!travellerUuid.equals(TravellerWaypointData.RegisteredTraveller.NIL_UUID)) {
            ClientPacketDistributor.sendToServer(new TravellerActionPayload(
                    TravellerActionPayload.ActionType.CLOSE_GUI,
                    travellerUuid.toString(), BlockPos.ZERO, 0));
        }
    }
}
