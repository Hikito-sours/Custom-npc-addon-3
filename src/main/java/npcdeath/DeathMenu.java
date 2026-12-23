package npcdeath;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public class DeathMenu extends AbstractContainerMenu {
    static final int MAX = 50;
    static final int PER_PAGE = 27;

    final NpcDeath.Config config;
    private final Entity npc; // только на сервере
    int count;
    int page;
    boolean spawnTab; // только на клиенте

    public DeathMenu(int windowId, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(windowId, inventory, NpcDeath.Config.CODEC.decode(buf), null);
    }

    DeathMenu(int windowId, Inventory inventory, NpcDeath.Config config, Entity npc) {
        super(NpcDeath.MENU.get(), windowId);
        this.config = config;
        this.npc = npc;
        this.count = Math.max(1, Math.min(MAX, config.data().getInt("count")));
        SimpleContainer crystals = new SimpleContainer(MAX);
        if (npc != null) {
            var saved = NpcDeath.loadCrystals(npc);
            for (int i = 0; i < MAX; i++) crystals.setItem(i, saved.get(i));
            // сохраняем сразу, чтобы предмет не потерялся и не задвоился
            crystals.addListener(c -> npc.getPersistentData().put(NpcDeath.CRYSTAL,
                    ContainerHelper.saveAllItems(new CompoundTag(), crystals.getItems(), npc.registryAccess())));
        }
        for (int i = 0; i < MAX; i++) {
            final int index = i;
            int place = i % PER_PAGE;
            addSlot(new Slot(crystals, i, 48 + place % 9 * 18, 52 + place / 9 * 18) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return isCrystal(stack);
                }

                @Override
                public int getMaxStackSize() {
                    return 1;
                }

                @Override
                public boolean isActive() {
                    return DeathMenu.this.npc != null
                            || (spawnTab && index / PER_PAGE == page && index < count);
                }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, 9 + row * 9 + col, 48 + col * 18, 136 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, 48 + col * 18, 194));
        }
    }

    // клиент сообщает серверу новое количество клеток
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id < 1 || id > MAX) return false;
        count = id;
        if (npc != null) {
            CompoundTag data = npc.getPersistentData();
            CompoundTag settings = data.getCompound(NpcDeath.KEY);
            settings.putInt("count", id);
            data.put(NpcDeath.KEY, settings);
        }
        return true;
    }

    private static boolean isCrystal(ItemStack stack) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getNamespace().equals("customnpcs") && id.getPath().contains("soulstone")
                && !NpcDeath.storedEntity(stack).isEmpty();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        boolean moved = index < MAX
                ? moveItemStackTo(stack, MAX, slots.size(), true)
                : isCrystal(stack) && moveItemStackTo(stack, 0, count, false);
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return npc == null || (!npc.isRemoved() && npc instanceof LivingEntity living
                && !living.isDeadOrDying() && player.distanceTo(npc) < 16);
    }
}
