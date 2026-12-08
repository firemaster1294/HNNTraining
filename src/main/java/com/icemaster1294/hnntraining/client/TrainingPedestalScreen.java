package com.icemaster1294.hnntraining.client;

import com.icemaster1294.hnntraining.TrainingPedestalBE;
import com.icemaster1294.hnntraining.TrainingPedestalMenu;
import com.icemaster1294.hnntraining.compat.HnnBridge;
import com.icemaster1294.hnntraining.compat.ModelProgress;
import com.icemaster1294.hnntraining.compat.ModelProgress.Status;
import dev.shadowsoffire.hostilenetworks.data.CachedModel;
import dev.shadowsoffire.hostilenetworks.data.ModelTier;
import dev.shadowsoffire.hostilenetworks.util.Color;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/**
 * Training Pedestal screen. Uses HNN's own Simulation Chamber and inventory textures, at the same size, so it looks
 * like one of its machines. All text is word-wrapped (or shrunk, for single-line headers) to stay inside its box, and
 * the wave preview scrolls (mouse wheel or the scrollbar) instead of growing the window.
 */
public class TrainingPedestalScreen extends AbstractContainerScreen<TrainingPedestalMenu> {
    private static final ResourceLocation BASE = new ResourceLocation("hostilenetworks", "textures/gui/sim_chamber.png");
    private static final ResourceLocation PLAYER = new ResourceLocation("hostilenetworks", "textures/gui/default_gui.png");

    private static final int WIDTH = 232;
    private static final int HEIGHT = 230;
    private static final int GREY = 0x8A9A98;
    private static final int DIM = 0x6F7F7C;
    private static final int RED = 0xFF5555;

    // Header box (top-left of the texture) and terminal area, gui-relative
    private static final int HEADER_X = 18, HEADER_W = 144;
    private static final int TEXT_X = 29;
    private static final int TEXT_Y = 51;
    private static final int MOB_X = 29, MOB_Y = 62, MOB_W = 70, MOB_H = 12, MOB_STEP = 14;
    private static final int FIGHT_X = 29, FIGHT_Y = 119, FIGHT_W = 175, FIGHT_H = 12;
    private static final int RIGHT_X = 104, RIGHT_W = 98;
    private static final int LIST_X = RIGHT_X, LIST_Y = 62, LIST_W = 90, ROW_H = 10, ROWS = 5;
    private static final int BAR_X = LIST_X + LIST_W + 3, BAR_W = 3, BAR_H = ROWS * ROW_H;

    /** One display line of the wave preview. {@code head} is only set on a wave's first line; {@code indent} aligns the body. */
    private record Line(String head, String body, int indent) {}

    // Eye button (show / hide the arena outline), in the cleared panel at the top right
    private static final int EYE_X = 186, EYE_Y = 18, EYE_W = 19, EYE_H = 14;
    private static final String[] EYE_ROWS = {
        "....#####....",
        "..##.....##..",
        ".#...ooo...#.",
        "#...ooooo...#",
        "#...ooooo...#",
        ".#...ooo...#.",
        "..##.....##..",
        "....#####....",
    };

    private record Seg(Component text, int color) {}

    private record MsgLine(String text, int color) {}

    private final TerminalButton[] mobButtons = new TerminalButton[4];
    private TerminalButton fightButton;
    private final List<Line> lines = new ArrayList<>();
    private CompoundTag lastSummary = new CompoundTag();
    private final List<MsgLine> message = new ArrayList<>();
    private String messageKey = "";
    private int messageTotal, messageTyped;
    private float killFrac, waveFrac; // updated 20x per second instead of every frame
    private int scroll;
    private boolean dragging;

    public TrainingPedestalScreen(TrainingPedestalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = WIDTH;
        this.imageHeight = HEIGHT;
    }

    private TrainingPedestalBE be() {
        return menu.getBE();
    }

    @Override
    protected void init() {
        super.init();
        for (int i = 0; i < 4; i++) {
            final int id = i;
            mobButtons[i] = addRenderableWidget(new TerminalButton(leftPos + MOB_X, topPos + MOB_Y + i * MOB_STEP, MOB_W, MOB_H, () -> press(id)));
        }
        fightButton = addRenderableWidget(new TerminalButton(leftPos + FIGHT_X, topPos + FIGHT_Y, FIGHT_W, FIGHT_H,
            () -> press(fightButtonId())));
        lastSummary = new CompoundTag();
        messageKey = "";
    }

    private void press(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private static boolean selectable(Status s) {
        return s == Status.READY || s == Status.CHALLENGE;
    }

    private int fightButtonId() {
        TrainingPedestalBE be = be();
        if (be.getPhase() == TrainingPedestalBE.Phase.FIGHTING) return TrainingPedestalMenu.BTN_ABORT;
        return be.getSelected() >= 0 && be.getOptionStatus(be.getSelected()) == Status.CHALLENGE
            ? TrainingPedestalMenu.BTN_CHALLENGE : TrainingPedestalMenu.BTN_FIGHT;
    }

    // ------------------------------------------------------------------ per-tick state

    @Override
    protected void containerTick() {
        super.containerTick();
        TrainingPedestalBE be = be();
        Status status = be.getStatus();
        TrainingPedestalBE.Phase phase = be.getPhase();
        boolean idle = phase == TrainingPedestalBE.Phase.IDLE;
        List<ResourceLocation> options = be.getOptions();
        boolean showButtons = !options.isEmpty();

        boolean anySelectable = false;
        for (int i = 0; i < 4; i++) {
            TerminalButton b = mobButtons[i];
            b.visible = showButtons && i < options.size();
            if (!b.visible) continue;
            Status os = be.getOptionStatus(i);
            boolean pickable = selectable(os);
            anySelectable |= pickable;
            b.set(entityName(options.get(i).toString()), os == Status.READY ? Color.WHITE : os == Status.CHALLENGE ? Color.AQUA : DIM, i == be.getSelected());
            b.active = idle && pickable;
            b.setHint(switch (os) {
                case READY -> Component.translatable("gui.hnntraining.upgrade_available");
                case CHALLENGE -> Component.translatable("gui.hnntraining.option_challenge", be.getOptionKills(i));
                case NEEDS_KILLS -> be.getOptionKills(i) > 0
                    ? Component.translatable("gui.hnntraining.option_world", be.getOptionKills(i))
                    : Component.translatable("gui.hnntraining.more_world");
                default -> Component.translatable("gui.hnntraining.max_level");
            });
        }

        Status selectedStatus = be.getSelected() >= 0 ? be.getOptionStatus(be.getSelected()) : Status.NO_MODEL;
        fightButton.visible = anySelectable || !idle;
        fightButton.setHint(null);
        if (fightButton.visible) {
            if (phase == TrainingPedestalBE.Phase.FIGHTING) {
                if (be.isAbortAllowed()) {
                    fightButton.set(Component.translatable("gui.hnntraining.abort"), RED, false);
                    fightButton.active = true;
                    fightButton.setHint(Component.translatable("gui.hnntraining.abort_tooltip"));
                } else {
                    fightButton.set(Component.translatable("gui.hnntraining.abort_not_possible"), DIM, false);
                    fightButton.active = false;
                    fightButton.setHint(Component.translatable("gui.hnntraining.abort_not_possible_tooltip"));
                }
            } else if (!idle) {
                fightButton.set(Component.translatable("gui.hnntraining.complete"), Color.AQUA, false);
                fightButton.active = false;
            } else if (!selectable(selectedStatus)) {
                fightButton.set(Component.translatable("gui.hnntraining.select_mob"), GREY, false);
                fightButton.active = false;
            } else if (!be.isArenaValid()) {
                fightButton.set(Component.translatable("gui.hnntraining.invalid_arena"), ChatFormatting.RED.getColor(), false);
                fightButton.active = false;
                if (!be.getArenaProblem().getString().isEmpty()) fightButton.setHint(be.getArenaProblem());
            } else if (selectedStatus == Status.CHALLENGE) {
                fightButton.set(Component.translatable("gui.hnntraining.challenge"), Color.AQUA, true);
                fightButton.active = true;
                fightButton.setHint(Component.translatable("gui.hnntraining.challenge_tooltip"));
            } else {
                fightButton.set(Component.translatable("gui.hnntraining.fight"), Color.LIME, true);
                fightButton.active = true;
            }
        }

        if (!be.getSummary().equals(lastSummary)) {
            lastSummary = be.getSummary().copy();
            rebuildLines();
        }
        scroll = Mth.clamp(scroll, 0, maxScroll());

        int msgWidth = showButtons ? RIGHT_W : FIGHT_W;
        String key = status.ordinal() + ":" + be.getKills() + ":" + be.isLearner() + ":" + msgWidth + ":" + be.getLearnerModels().size() + ":" + anySelectable;
        if (!key.equals(messageKey)) {
            messageKey = key;
            rebuildMessage(status, be.getKills(), be.isLearner(), msgWidth);
        }
        messageTyped = Math.min(messageTotal, messageTyped + 2);
        killFrac = killFraction();
        waveFrac = waveFraction();
    }

    // ------------------------------------------------------------------ text wrapping

    /** Greedy word wrap. The first line may have a different width (a hanging head), and very long words are split. */
    private List<String> wrap(String text, int firstWidth, int restWidth) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int limit = Math.max(8, firstWidth);
        restWidth = Math.max(8, restWidth);
        for (String word : text.split(" ")) {
            if (word.isEmpty()) continue;
            String candidate = cur.length() == 0 ? word : cur + " " + word;
            if (font.width(candidate) <= limit) {
                cur.setLength(0);
                cur.append(candidate);
                continue;
            }
            if (cur.length() > 0) {
                out.add(cur.toString());
                cur.setLength(0);
                limit = restWidth;
            }
            while (font.width(word) > limit) {
                String cut = font.plainSubstrByWidth(word, limit);
                if (cut.isEmpty()) cut = word.substring(0, 1);
                out.add(cut);
                word = word.substring(cut.length());
                limit = restWidth;
            }
            cur.append(word);
        }
        if (cur.length() > 0 || out.isEmpty()) out.add(cur.toString());
        return out;
    }

    private void rebuildMessage(Status status, int kills, boolean learner, int width) {
        message.clear();
        List<MsgLine> raw = new ArrayList<>();
        switch (status) {
            case NO_MODEL -> raw.add(new MsgLine(I18n.get(learner ? "gui.hnntraining.learner_empty" : "gui.hnntraining.insert_model"), Color.AQUA));
            case NEEDS_KILLS -> {
                if (learner) {
                    raw.add(new MsgLine(I18n.get("gui.hnntraining.none_ready"), RED));
                    raw.add(new MsgLine(I18n.get("gui.hnntraining.learner_hint"), GREY));
                } else {
                    raw.add(new MsgLine(I18n.get("gui.hnntraining.more_world"), RED));
                    if (kills > 0) raw.add(new MsgLine(I18n.get(kills == 1 ? "gui.hnntraining.kill_remaining" : "gui.hnntraining.kills_remaining", kills), Color.WHITE));
                    raw.add(new MsgLine(I18n.get("gui.hnntraining.train_hint"), GREY));
                }
            }
            case MAX_TIER -> raw.add(new MsgLine(I18n.get("gui.hnntraining.max_level"), RED));
            default -> {}
        }
        for (MsgLine m : raw) {
            for (String part : wrap(m.text(), width, width)) message.add(new MsgLine(part, m.color()));
        }
        messageTotal = message.stream().mapToInt(m -> m.text().length()).sum();
        messageTyped = 0;
    }

    private void rebuildLines() {
        lines.clear();
        ListTag perWave = lastSummary.getList("PerWave", Tag.TAG_COMPOUND);
        int first = lastSummary.getBoolean("Challenge") ? 0 : 1;
        for (int i = 0; i < perWave.size(); i++) {
            CompoundTag w = perWave.getCompound(i);
            int max = w.getInt("Max");
            String head = I18n.get("gui.hnntraining.wave_label", i + first);
            String body = I18n.get(max == 1 ? "gui.hnntraining.mob_count_one" : "gui.hnntraining.mob_count", range(w.getInt("Min"), max));
            lines.add(new Line(head, body, font.width(head) + 4));
        }
    }

    private int maxScroll() {
        return Math.max(0, lines.size() - ROWS);
    }

    // ------------------------------------------------------------------ rendering

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        renderButtonTooltips(g, mouseX, mouseY);
        if (overEye(mouseX, mouseY)) {
            g.renderTooltip(font, Component.translatable(be().isShowArena() ? "gui.hnntraining.arena_shown" : "gui.hnntraining.arena_hidden"), mouseX, mouseY);
        }
        renderTooltip(g, mouseX, mouseY);
    }

    private void renderButtonTooltips(GuiGraphics g, int mouseX, int mouseY) {
        List<TerminalButton> all = new ArrayList<>(List.of(mobButtons));
        all.add(fightButton);
        for (TerminalButton b : all) {
            if (b.visible && b.isHovered() && b.hint() != null) {
                g.renderTooltip(font, font.split(b.hint(), 170), mouseX, mouseY);
                return;
            }
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int left = leftPos, top = topPos;
        g.blit(BASE, left + 8, top, 0, 0, 216, 141, 256, 256);
        g.fill(left + 8 + 163, top + 4, left + 8 + 209, top + 47, 0xFF111111); // hides the three unused boxes of the texture
        g.blit(BASE, left - 14, top, 0, 141, 18, 18, 256, 256); // model slot frame

        // Left bar: kill progress. Right bar: wave progress. The sprite at (18,141) is a black mask over the empty part.
        g.blit(BASE, left + 14, top + 48, 18, 141, 7, 87 - Mth.ceil(87F * killFrac), 256, 256);
        g.blit(BASE, left + 211, top + 48, 18, 141, 7, 87 - Mth.ceil(87F * waveFrac), 256, 256);

        g.blit(PLAYER, left + 28, top + 145, 0, 0, 176, 90, 256, 256);

        // Scrollbar track and thumb (only when the list is longer than the viewport)
        if (showSummary() && maxScroll() > 0) {
            int x = left + BAR_X, y = top + LIST_Y;
            g.fill(x, y, x + BAR_W, y + BAR_H, 0xFF14201E);
            int thumbH = Math.max(8, BAR_H * ROWS / lines.size());
            int thumbY = y + (BAR_H - thumbH) * scroll / maxScroll();
            g.fill(x, thumbY, x + BAR_W, thumbY + thumbH, dragging ? 0xFF00FFC0 : 0xFF198C78);
        }
    }

    private float killFraction() {
        TrainingPedestalBE be = be();
        if (be.isLearner() && be.getSelectedModel().isEmpty()) {
            int n = be.getOptions().size();
            if (n == 0) return 0F;
            int ready = 0;
            for (int i = 0; i < n; i++) if (be.getOptionStatus(i) == Status.READY) ready++;
            return ready / (float) n;
        }
        ItemStack stack = be.getSelectedModel().isEmpty() ? be.getContainerStack() : be.getSelectedModel();
        switch (ModelProgress.status(stack)) {
            case READY, MAX_TIER: return 1F;
            case NEEDS_KILLS: {
                CachedModel cm = new CachedModel(stack, 0);
                if (!cm.isValid()) return 0F;
                int span = cm.getNextTierData() - cm.getTierData();
                return span <= 0 ? 0F : Mth.clamp((cm.getData() - cm.getTierData()) / (float) span, 0F, 1F);
            }
            default: return 0F;
        }
    }

    private float waveFraction() {
        TrainingPedestalBE be = be();
        if (be.getPhase() == TrainingPedestalBE.Phase.FLOURISH) return 1F;
        if (be.getPhase() == TrainingPedestalBE.Phase.FIGHTING && be.getTotalWaves() > 0) {
            return Mth.clamp(be.getCurWave() / (float) be.getTotalWaves(), 0F, 1F);
        }
        return 0F;
    }

    private boolean showSummary() {
        TrainingPedestalBE be = be();
        return be.getPhase() == TrainingPedestalBE.Phase.IDLE && be.getSelected() >= 0 && selectable(be.getOptionStatus(be.getSelected())) && !lines.isEmpty();
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        drawEye(g, overEye(mouseX, mouseY));
        drawHeader(g);
        drawTerminal(g);
    }

    // ---- eye button

    private boolean overEye(double mouseX, double mouseY) {
        double rx = mouseX - leftPos, ry = mouseY - topPos;
        return rx >= EYE_X && rx < EYE_X + EYE_W && ry >= EYE_Y && ry < EYE_Y + EYE_H;
    }

    /** A pixel-art eye: open (turquoise) while the outline is shown, grey with a red X when it is hidden. */
    private void drawEye(GuiGraphics g, boolean hovered) {
        boolean on = be().isShowArena();
        g.fill(EYE_X - 1, EYE_Y - 1, EYE_X + EYE_W + 1, EYE_Y + EYE_H + 1, hovered ? 0xFF00FFC0 : 0xFF198C78);
        g.fill(EYE_X, EYE_Y, EYE_X + EYE_W, EYE_Y + EYE_H, 0xFF000000);
        int ix = EYE_X + (EYE_W - 13) / 2, iy = EYE_Y + (EYE_H - 8) / 2;
        int line = on ? 0xFF00FFC0 : 0xFF6F7F7C, pupil = on ? 0xFFFFFFFF : 0xFF6F7F7C;
        for (int row = 0; row < EYE_ROWS.length; row++) {
            for (int col = 0; col < 13; col++) {
                char c = EYE_ROWS[row].charAt(col);
                if (c == '.') continue;
                g.fill(ix + col, iy + row, ix + col + 1, iy + row + 1, c == 'o' ? pupil : line);
            }
        }
        if (!on) { // the slash through the eye
            for (int row = 0; row < 8; row++) {
                int x = Math.round(row * 12f / 7f);
                g.fill(ix + x, iy + row, ix + x + 2, iy + row + 1, 0xFFFF5555);
                g.fill(ix + 11 - x, iy + row, ix + 13 - x, iy + row + 1, 0xFFFF5555);
            }
        }
    }

    // ---- header (top-left box): three short lines, each shrunk to fit if it is too long

    private void drawHeader(GuiGraphics g) {
        TrainingPedestalBE be = be();
        ItemStack model = be.getSelectedModel();

        if (be.getStatus() == Status.NO_MODEL && !be.isLearner()) {
            drawSegments(g, HEADER_X, 9, HEADER_W, new Seg(title, Color.AQUA));
            return;
        }

        if (model.isEmpty()) { // a Deep Learner with nothing picked yet
            int n = be.getLearnerModels().size();
            drawSegments(g, HEADER_X, 9, HEADER_W,
                new Seg(Component.translatable("gui.hnntraining.learner"), Color.WHITE),
                new Seg(Component.translatable(n == 1 ? "gui.hnntraining.model_count_one" : "gui.hnntraining.model_count", n), Color.LIME));
            if (n > 0) {
                int ready = 0;
                for (int i = 0; i < be.getOptions().size(); i++) if (selectable(be.getOptionStatus(i))) ready++;
                drawSegments(g, HEADER_X, 21, HEADER_W,
                    new Seg(Component.translatable("gui.hnntraining.ready_count", ready, n), ready > 0 ? Color.LIME : Color.WHITE));
                if (ready == 0) {
                    drawSegments(g, HEADER_X, 33, HEADER_W, new Seg(Component.translatable("gui.hnntraining.none_ready"), RED));
                }
            }
            return;
        }

        ModelTier tier = HnnBridge.tier(model);
        // What the pedestal decided for this model (it knows the config); learners report per model.
        Status status = be.isLearner() ? be.getOptionStatus(be.getSelected()) : be.getStatus();
        drawSegments(g, HEADER_X, 9, HEADER_W,
            new Seg(Component.translatable("gui.hnntraining.target"), Color.WHITE),
            new Seg(HnnBridge.modelName(model), Color.LIME));

        List<Seg> tierLine = new ArrayList<>();
        tierLine.add(new Seg(Component.translatable("gui.hnntraining.tier"), Color.WHITE));
        tierLine.add(new Seg(tier.getComponent(), tier.color()));
        if (status != Status.MAX_TIER) {
            tierLine.add(new Seg(Component.translatable("gui.hnntraining.tier_arrow"), Color.WHITE));
            tierLine.add(new Seg(tier.next().getComponent(), tier.next().color()));
        }
        drawSegments(g, HEADER_X, 21, HEADER_W, tierLine.toArray(new Seg[0]));

        Seg state = switch (status) {
            case READY -> new Seg(Component.translatable("gui.hnntraining.upgrade_available"), Color.LIME);
            case CHALLENGE -> new Seg(Component.translatable("gui.hnntraining.more_kills"), RED);
            case NEEDS_KILLS -> new Seg(Component.translatable("gui.hnntraining.more_world"), RED);
            default -> new Seg(Component.translatable("gui.hnntraining.max_level"), RED);
        };
        drawSegments(g, HEADER_X, 33, HEADER_W, state);
    }

    /** Draws coloured pieces of text on one line, shrinking the whole line (down to 60%) if it would not fit. */
    private void drawSegments(GuiGraphics g, int x, int y, int maxWidth, Seg... segs) {
        int total = 0;
        for (Seg s : segs) total += font.width(s.text());
        float scale = total > maxWidth ? Math.max(0.6f, maxWidth / (float) total) : 1f;
        g.pose().pushPose();
        g.pose().translate(x, y + (1f - scale) * 4f, 0);
        g.pose().scale(scale, scale, 1f);
        int cx = 0;
        for (Seg s : segs) {
            g.drawString(font, s.text(), cx, 0, s.color(), false);
            cx += font.width(s.text());
        }
        g.pose().popPose();
    }

    // ---- terminal area (black panel)

    private void drawTerminal(GuiGraphics g) {
        TrainingPedestalBE be = be();
        Status status = be.getStatus();
        boolean showButtons = !be.getOptions().isEmpty();
        boolean idle = be.getPhase() == TrainingPedestalBE.Phase.IDLE;
        boolean anySelectable = false;
        for (int i = 0; i < be.getOptions().size(); i++) anySelectable |= selectable(be.getOptionStatus(i));

        if (showButtons) {
            Component heading = Component.translatable(idle ? "gui.hnntraining.targets" : "gui.hnntraining.in_progress");
            drawSegments(g, TEXT_X, TEXT_Y, MOB_W, new Seg(heading, idle ? Color.AQUA : Color.LIME));
        }

        if (!idle) { // fight running: progress and mobs left (no timers; warnings come as chat / action-bar messages)
            drawSegments(g, RIGHT_X, TEXT_Y, RIGHT_W, new Seg(Component.translatable("gui.hnntraining.progress", be.getDisplayWave(), be.getDisplayTotal()), Color.AQUA));
            drawWrapped(g, I18n.get("gui.hnntraining.remaining", be.getRemaining()), RIGHT_X, LIST_Y, RIGHT_W, Color.WHITE);
            return;
        }

        if (showSummary()) {
            CompoundTag summary = be.getSummary();
            drawSegments(g, RIGHT_X, TEXT_Y, RIGHT_W,
                new Seg(Component.translatable("gui.hnntraining.summary", summary.getInt("Waves"), range(summary.getInt("Min"), summary.getInt("Max"))), Color.AQUA));
            for (int i = 0; i < ROWS; i++) {
                int idx = scroll + i;
                if (idx >= lines.size()) break;
                Line l = lines.get(idx);
                int y = LIST_Y + i * ROW_H;
                if (!l.head().isEmpty()) g.drawString(font, l.head(), LIST_X, y, Color.LIME, false);
                g.drawString(font, l.body(), LIST_X + l.indent(), y, Color.WHITE, false);
            }
            return;
        }

        if (anySelectable) { // something can be picked, but nothing is yet
            String key = status == Status.CHALLENGE ? "gui.hnntraining.challenge_prompt" : "gui.hnntraining.pick_mob";
            drawWrapped(g, I18n.get(key), RIGHT_X, TEXT_Y, RIGHT_W, GREY);
            return;
        }

        // Messages (no model / more mobs needed / max level / nothing ready), typed out like HNN's terminals.
        int x = showButtons ? RIGHT_X : TEXT_X;
        int y = TEXT_Y;
        int left = messageTyped;
        for (MsgLine m : message) {
            int n = Math.min(left, m.text().length());
            if (n > 0) g.drawString(font, m.text().substring(0, n), x, y, m.color(), false);
            left -= n;
            y += 11;
        }
    }

    /** Draws word-wrapped text and returns the y position after it. */
    private int drawWrapped(GuiGraphics g, String text, int x, int y, int width, int color) {
        for (String part : wrap(text, width, width)) {
            g.drawString(font, part, x, y, color, false);
            y += 10;
        }
        return y;
    }

    // ------------------------------------------------------------------ scrolling input

    private boolean overList(double mouseX, double mouseY) {
        double relX = mouseX - leftPos, relY = mouseY - topPos;
        return relX >= LIST_X && relX < BAR_X + BAR_W && relY >= LIST_Y && relY < LIST_Y + ROWS * ROW_H;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (showSummary() && maxScroll() > 0 && overList(mouseX, mouseY)) {
            scroll = Mth.clamp(scroll - (int) Math.signum(delta), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && overEye(mouseX, mouseY)) {
            press(TrainingPedestalMenu.BTN_ARENA);
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
            return true;
        }
        if (button == 0 && showSummary() && maxScroll() > 0) {
            double relX = mouseX - leftPos, relY = mouseY - topPos;
            if (relX >= BAR_X - 1 && relX < BAR_X + BAR_W + 1 && relY >= LIST_Y && relY < LIST_Y + BAR_H) {
                dragging = true;
                dragTo(mouseY);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (dragging) {
            dragTo(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void dragTo(double mouseY) {
        float frac = (float) ((mouseY - topPos - LIST_Y) / BAR_H);
        scroll = Mth.clamp(Math.round(frac * maxScroll()), 0, maxScroll());
    }

    // ------------------------------------------------------------------ helpers

    private static String range(int min, int max) {
        return min == max ? String.valueOf(max) : min + "-" + max;
    }

    private static Component entityName(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl != null) {
            EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(rl);
            if (type != null) return type.getDescription();
        }
        return Component.literal(id);
    }
}
