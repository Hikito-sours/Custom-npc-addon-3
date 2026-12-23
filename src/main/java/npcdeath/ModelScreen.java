package npcdeath;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.math.BigDecimal;

public class ModelScreen extends Screen {
    private static final String[] NAMES = {"Голова", "Тело", "Правая рука", "Левая рука", "Правая нога", "Левая нога"};
    private static final String[] ROWS = {"Размер", "Сдвиг", "Поворот"};
    private final int id;
    private final CompoundTag data;
    private final EditBox[] boxes = new EditBox[9];
    private int part;

    ModelScreen(int id, CompoundTag data) {
        super(Component.literal("Модель NPC: X  Y  Z"));
        this.id = id;
        this.data = data;
    }

    @Override
    protected void init() {
        int x = width / 2 - 60;
        int y = height / 2 - 70;
        addRenderableWidget(Button.builder(Component.literal(NAMES[part]), b -> {
            store();
            part = (part + 1) % NAMES.length;
            rebuildWidgets();
        }).bounds(x, y + 16, 156, 20).build());
        for (int i = 0; i < 9; i++) {
            EditBox box = new EditBox(font, x + (i % 3) * 54, y + 44 + (i / 3) * 24, 48, 18, Component.empty());
            box.setMaxLength(10);
            box.setFilter(s -> s.matches("-?\\d*([.,]\\d*)?"));
            String key = ModelData.PARTS[part] + i;
            double value = data.contains(key) ? data.getDouble(key) : (i < 3 ? 1 : 0);
            box.setValue(BigDecimal.valueOf(value).stripTrailingZeros().toPlainString());
            boxes[i] = addRenderableWidget(box);
        }
        addRenderableWidget(Button.builder(Component.literal("Сохранить"), b -> {
            store();
            PacketDistributor.sendToServer(new ModelData(id, data.copy()));
            onClose();
        }).bounds(x, y + 120, 156, 20).build());
    }

    // запоминаем поля текущей части
    private void store() {
        for (int i = 0; i < 9; i++) {
            double value;
            try {
                value = Double.parseDouble(boxes[i].getValue().replace(',', '.'));
            } catch (NumberFormatException e) {
                value = i < 3 ? 1 : 0;
            }
            data.putDouble(ModelData.PARTS[part] + i, value);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        g.blit(DeathScreen.BACKGROUND, width / 2 - 128, height / 2 - 100, 0, 0, 256, 217);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        int y = height / 2 - 70;
        g.drawString(font, title, width / 2 - font.width(title) / 2, y, 0x404040, false);
        for (int i = 0; i < 3; i++) {
            g.drawString(font, ROWS[i], width / 2 - 110, y + 49 + i * 24, 0x404040, false);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
