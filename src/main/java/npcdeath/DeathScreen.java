package npcdeath;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class DeathScreen extends AbstractContainerScreen<DeathMenu> {
    // картинки берём из самого Custom NPCs
    static final ResourceLocation BACKGROUND =
            ResourceLocation.fromNamespaceAndPath("customnpcs", "textures/gui/menubg.png");
    private static final ResourceLocation SLOT =
            ResourceLocation.fromNamespaceAndPath("customnpcs", "textures/gui/slot.png");
    private static final String[] TABS = {"Взрыв", "Спавн", "Действия", "Статы"};
    private static final String[] STAT_KEYS = {"dealt", "taken", "speed", "size"};
    private static final String[] STAT_NAMES = {"Урон x", "Получает x", "Скорость x", "Размер x"};
    private static final String DECIMAL = "\\d*([.,]\\d*)?";

    private final List<List<AbstractWidget>> pages = new ArrayList<>();
    private final EditBox[] stats = new EditBox[4];
    private EditBox power, delay, count, effect, message, command;
    private Button previous, next;
    private CompoundTag state;
    private int tab;

    public DeathScreen(DeathMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 256;
        imageHeight = 217;
        state = menu.config.data().copy();
    }

    @EventBusSubscriber(modid = "npcdeath", bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class Setup {
        @SubscribeEvent
        public static void screens(RegisterMenuScreensEvent event) {
            event.register(NpcDeath.MENU.get(), DeathScreen::new);
        }
    }

    @Override
    protected void init() {
        if (power != null) state = collect(); // при изменении размера окна
        super.init();
        topPos += 10;
        pages.clear();
        for (int i = 0; i < TABS.length; i++) pages.add(new ArrayList<>());

        // взрыв
        power = box(0, 110, 30, 100, number("power", 0), DECIMAL, 12);
        delay = box(0, 110, 58, 100, number("delay", 0), DECIMAL, 12);
        toggle(0, "blocks", "Ломать блоки", 46, 88);

        // спавн
        count = box(1, 110, 26, 40, String.valueOf(menu.count), "\\d{0,2}", 2);
        count.setResponder(this::countChanged);
        previous = add(1, Button.builder(Component.literal("<"), b -> { menu.page--; refresh(); })
                .bounds(leftPos + 48, topPos + 110, 20, 18).build());
        next = add(1, Button.builder(Component.literal(">"), b -> { menu.page++; refresh(); })
                .bounds(leftPos + 190, topPos + 110, 20, 18).build());

        // действия
        toggle(2, "lightning", "Молния", 16, 22);
        toggle(2, "fire", "Огонь", 132, 22);
        effect = box(2, 16, 56, 224, state.getString("effect"), null, 256);
        message = box(2, 16, 82, 224, state.getString("message"), null, 256);
        command = box(2, 16, 108, 224, state.getString("command"), null, 256);

        // статы
        for (int i = 0; i < 4; i++) {
            stats[i] = box(3, 110, 26 + i * 24, 100, number(STAT_KEYS[i], 1), DECIMAL, 12);
        }

        for (int i = 0; i < TABS.length; i++) {
            final int n = i;
            addRenderableWidget(Button.builder(Component.literal(TABS[i]), b -> show(n))
                    .bounds(leftPos + i * 51, topPos - 20, 51, 20).build()).active = i != tab;
        }
        addRenderableWidget(Button.builder(Component.literal("Модель"), b -> {
            save();
            int id = menu.config.id();
            CompoundTag model = menu.config.data().getCompound("model").copy();
            onClose();
            minecraft.setScreen(new ModelScreen(id, model));
        }).bounds(leftPos + 204, topPos - 20, 52, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Сохранить"), b -> {
            save();
            onClose();
        }).bounds(leftPos + 186, topPos + 4, 64, 16).build());
        refresh();
    }

    private void show(int n) {
        state = collect();
        tab = n;
        setFocused(null);
        rebuildWidgets();
    }

    private void refresh() {
        menu.spawnTab = tab == 1;
        for (int i = 0; i < pages.size(); i++) {
            for (AbstractWidget widget : pages.get(i)) widget.visible = i == tab;
        }
        int last = (menu.count - 1) / DeathMenu.PER_PAGE;
        menu.page = Math.max(0, Math.min(menu.page, last));
        previous.visible = tab == 1 && menu.page > 0;
        next.visible = tab == 1 && menu.page < last;
    }

    private void countChanged(String value) {
        if (value.isEmpty()) return;
        int n = Math.max(1, Math.min(DeathMenu.MAX, Integer.parseInt(value)));
        menu.count = n;
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, n);
        refresh();
    }

    private <T extends AbstractWidget> T add(int page, T widget) {
        pages.get(page).add(widget);
        return addRenderableWidget(widget);
    }

    private EditBox box(int page, int x, int y, int w, String value, String pattern, int length) {
        EditBox box = new EditBox(font, leftPos + x, topPos + y, w, 16, Component.empty());
        box.setMaxLength(length);
        if (pattern != null) box.setFilter(s -> s.matches(pattern));
        box.setValue(value);
        return add(page, box);
    }

    private void toggle(int page, String key, String name, int x, int y) {
        add(page, Button.builder(label(name, state.getBoolean(key)), b -> {
            state.putBoolean(key, !state.getBoolean(key));
            b.setMessage(label(name, state.getBoolean(key)));
        }).bounds(leftPos + x, topPos + y, 108, 20).build());
    }

    private CompoundTag collect() {
        CompoundTag out = state.copy();
        out.remove("model");
        out.putDouble("power", parse(power, 0));
        out.putDouble("delay", parse(delay, 0));
        out.putInt("count", menu.count);
        out.putString("effect", effect.getValue());
        out.putString("message", message.getValue());
        out.putString("command", command.getValue());
        for (int i = 0; i < 4; i++) out.putDouble(STAT_KEYS[i], parse(stats[i], 1));
        return out;
    }

    private void save() {
        PacketDistributor.sendToServer(new NpcDeath.Config(menu.config.id(), collect()));
    }

    private static Component label(String name, boolean on) {
        return Component.literal(name + ": " + (on ? "да" : "нет"));
    }

    private String number(String key, double fallback) {
        double v = state.contains(key) ? state.getDouble(key) : fallback;
        return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }

    private static double parse(EditBox box, double fallback) {
        try {
            return Double.parseDouble(box.getValue().replace(',', '.'));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // чтобы клавиша инвентаря не закрывала окно во время ввода
    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key != 256 && getFocused() instanceof EditBox box && box.canConsumeInput()) {
            box.keyPressed(key, scan, mods);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        g.blit(BACKGROUND, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        menu.slots.stream().filter(s -> s.isActive())
                .forEach(s -> g.blit(SLOT, leftPos + s.x - 1, topPos + s.y - 1, 0, 0, 18, 18));
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        text(g, "После смерти", 8, 8);
        if (tab == 0) {
            text(g, "Сила взрыва", 16, 34);
            text(g, "Задержка, с", 16, 62);
        } else if (tab == 1) {
            text(g, "Сколько NPC", 16, 30);
            text(g, "1 клетка = 1 NPC", 156, 30);
            text(g, "Страница " + (menu.page + 1), 102, 115);
        } else if (tab == 2) {
            text(g, "Эффект убийце (ID)", 16, 46);
            text(g, "Сообщение в чат", 16, 73);
            text(g, "Команда", 16, 99);
        } else {
            for (int i = 0; i < 4; i++) text(g, STAT_NAMES[i], 16, 30 + i * 24);
        }
    }

    private void text(GuiGraphics g, String value, int x, int y) {
        g.drawString(font, value, x, y, 0x404040, false);
    }
}
