package npcdeath;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.world.ContainerHelper;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.phys.Vec3;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod("npcdeath")
public class NpcDeath {
    static final String KEY = "npcdeath";
    static final String CRYSTAL = "npcdeath_crystal";
    private static final String STATS = "npcdeath_stats";
    public static final String MODEL = "npcdeath_model";
    private static final String DONE = "npcdeath_done";
    private static final List<Boom> QUEUE = new ArrayList<>();
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, "npcdeath");
    static final Supplier<MenuType<DeathMenu>> MENU =
            MENUS.register("death", () -> IMenuTypeExtension.create(DeathMenu::new));

    public record Config(int id, CompoundTag data) implements CustomPacketPayload {
        public static final Type<Config> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath("npcdeath", "config"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Config> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Config::id,
                ByteBufCodecs.COMPOUND_TAG, Config::data,
                Config::new);

        @Override
        public Type<Config> type() {
            return TYPE;
        }
    }

    private static final class Boom {
        final ServerLevel level;
        final double x, y, z;
        final CompoundTag tag;
        final NonNullList<ItemStack> crystals;
        final LivingEntity killer;
        int ticks;

        Boom(ServerLevel level, LivingEntity e, CompoundTag tag, NonNullList<ItemStack> crystals) {
            this.level = level;
            this.x = e.getX();
            this.y = e.getY() + 0.5;
            this.z = e.getZ();
            this.tag = tag;
            this.crystals = crystals;
            this.killer = e.getKillCredit();
            this.ticks = (int) Math.round(tag.getDouble("delay") * 20);
        }
    }

    public NpcDeath(IEventBus modBus) {
        MENUS.register(modBus);
        modBus.addListener(this::registerPackets);
        NeoForge.EVENT_BUS.addListener(this::onInteract);
        NeoForge.EVENT_BUS.addListener(this::onDamage);
        NeoForge.EVENT_BUS.addListener(this::onTrack);
        NeoForge.EVENT_BUS.addListener(this::onEntityTick);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> QUEUE.clear());
    }

    private void registerPackets(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Config.TYPE, Config.CODEC, NpcDeath::handle);
        event.registrar("1").playBidirectional(ModelData.TYPE, ModelData.CODEC, NpcDeath::handleModel);
    }

    private static void handleModel(ModelData msg, IPayloadContext ctx) {
        Entity npc = ctx.player().level().getEntity(msg.id());
        if (npc == null || !isNpc(npc)) return;
        if (ctx.flow().isClientbound()) {
            npc.getPersistentData().put(MODEL, msg.data().copy());
            return;
        }
        if (!(ctx.player() instanceof ServerPlayer player) || !player.hasPermissions(2)
                || player.distanceTo(npc) > 16) return;
        CompoundTag clean = new CompoundTag();
        for (String part : ModelData.PARTS) {
            for (int i = 0; i < 9; i++) {
                String key = part + i;
                if (!msg.data().contains(key)) continue;
                double v = msg.data().getDouble(key);
                if (Double.isFinite(v)) clean.putDouble(key, Math.max(-360, Math.min(360, v)));
            }
        }
        npc.getPersistentData().put(MODEL, clean);
        PacketDistributor.sendToPlayersTrackingEntity(npc, new ModelData(npc.getId(), clean));
    }

    private void onTrack(PlayerEvent.StartTracking event) {
        Entity e = event.getTarget();
        if (event.getEntity() instanceof ServerPlayer player && isNpc(e)) {
            PacketDistributor.sendToPlayer(player,
                    new ModelData(e.getId(), e.getPersistentData().getCompound(MODEL).copy()));
        }
    }

    static boolean isNpc(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace().equals("customnpcs")
                && e instanceof LivingEntity;
    }

    private static void handle(Config msg, IPayloadContext ctx) {
        if (!(ctx.player() instanceof ServerPlayer player) || !player.hasPermissions(2)) return;
        if (!(player.containerMenu instanceof DeathMenu menu) || menu.config.id() != msg.id()) return;
        Entity npc = player.serverLevel().getEntity(msg.id());
        if (npc == null || !isNpc(npc) || player.distanceTo(npc) > 16) return;
        CompoundTag in = msg.data();
        CompoundTag tag = new CompoundTag();
        tag.putDouble("power", clamp(in.getDouble("power"), 100));
        tag.putDouble("delay", clamp(in.getDouble("delay"), 3600));
        tag.putInt("count", Math.max(1, Math.min(50, in.getInt("count"))));
        for (String key : new String[]{"blocks", "lightning", "fire"}) {
            tag.putBoolean(key, in.getBoolean(key));
        }
        for (String key : new String[]{"effect", "message", "command"}) {
            String value = in.getString(key);
            tag.putString(key, value.substring(0, Math.min(256, value.length())));
        }
        npc.getPersistentData().put(KEY, tag);
        CompoundTag stats = new CompoundTag();
        for (String key : new String[]{"dealt", "taken", "speed", "size"}) {
            stats.putDouble(key, clamp(in.getDouble(key), 100));
        }
        npc.getPersistentData().put(STATS, stats);
        apply((LivingEntity) npc, stats);
    }

    private static double clamp(double v, double max) {
        return Double.isFinite(v) ? Math.max(0, Math.min(max, v)) : 0;
    }

    // Оператор: Shift + правый клик палкой по NPC
    private void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !event.getItemStack().is(Items.STICK)) return;
        if (!event.getEntity().isShiftKeyDown() || !isNpc(event.getTarget())) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            if (!player.hasPermissions(2)) return;
            Entity npc = event.getTarget();
            CompoundTag tag = npc.getPersistentData().getCompound(KEY);
            boolean busy = player.server.getPlayerList().getPlayers().stream().anyMatch(other -> other != player
                    && other.containerMenu instanceof DeathMenu m && m.config.id() == npc.getId());
            if (busy) return;
            Config config = new Config(npc.getId(),
                    tag.copy().merge(npc.getPersistentData().getCompound(STATS).copy()));
            config.data().put("model", npc.getPersistentData().getCompound(MODEL).copy());
            player.openMenu(new SimpleMenuProvider(
                    (windowId, inventory, p) -> new DeathMenu(windowId, inventory, config, npc),
                    Component.literal("После смерти NPC")), buf -> Config.CODEC.encode(buf, config));
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    // Смерть ловим по тику: мод NPC может обрабатывать её по-своему
    private void onEntityTick(EntityTickEvent.Post event) {
        Entity e = event.getEntity();
        if (!(e.level() instanceof ServerLevel level) || !isNpc(e)) return;
        CompoundTag data = e.getPersistentData();
        // раз в секунду возвращаем множители, если мод NPC пересоздал атрибуты
        if (e.tickCount % 20 == 1 && data.contains(STATS)) apply((LivingEntity) e, data.getCompound(STATS));
        if (!((LivingEntity) e).isDeadOrDying()) {
            data.remove(DONE);
            return;
        }
        if (data.getBoolean(DONE)) return;
        data.putBoolean(DONE, true);
        CompoundTag tag = data.getCompound(KEY).copy();
        NonNullList<ItemStack> crystals = loadCrystals(e);
        if (tag.isEmpty() && crystals.stream().allMatch(ItemStack::isEmpty)) return;
        QUEUE.add(new Boom(level, (LivingEntity) e, tag, crystals));
    }

    private static double mult(CompoundTag stats, String key) {
        return stats.contains(key) ? stats.getDouble(key) : 1;
    }

    private static void apply(LivingEntity npc, CompoundTag stats) {
        modify(npc, Attributes.MOVEMENT_SPEED, "speed", mult(stats, "speed"));
        modify(npc, Attributes.SCALE, "size", mult(stats, "size"));
    }

    private static void modify(LivingEntity npc, Holder<Attribute> attribute, String name, double mult) {
        AttributeInstance instance = npc.getAttribute(attribute);
        if (instance == null) return;
        instance.addOrReplacePermanentModifier(new AttributeModifier(
                ResourceLocation.fromNamespaceAndPath("npcdeath", name),
                mult - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    private void onDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity().level().isClientSide) return;
        float amount = event.getAmount();
        Entity attacker = event.getSource().getEntity();
        if (attacker != null && isNpc(attacker)) {
            amount *= (float) mult(attacker.getPersistentData().getCompound(STATS), "dealt");
        }
        if (isNpc(event.getEntity())) {
            amount *= (float) mult(event.getEntity().getPersistentData().getCompound(STATS), "taken");
        }
        event.setAmount(amount);
    }

    private void onServerTick(ServerTickEvent.Post event) {
        List<Boom> ready = new ArrayList<>();
        QUEUE.removeIf(b -> {
            if (b.ticks-- > 0) return false;
            ready.add(b);
            return true;
        });
        ready.forEach(NpcDeath::run);
    }

    private static void run(Boom b) {
        double power = b.tag.getDouble("power");
        if (power > 0) {
            b.level.explode(null, b.x, b.y, b.z, (float) power,
                    b.tag.getBoolean("blocks") ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE);
        }
        BlockPos center = BlockPos.containing(b.x, b.y, b.z);
        if (b.tag.getBoolean("fire")) {
            for (BlockPos pos : BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(2, 1, 2))) {
                if (BaseFireBlock.canBePlacedAt(b.level, pos, Direction.NORTH)) {
                    b.level.setBlockAndUpdate(pos, BaseFireBlock.getState(b.level, pos));
                }
            }
        }
        if (b.tag.getBoolean("lightning")) {
            LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(b.level);
            if (bolt != null) {
                bolt.moveTo(b.x, b.y, b.z);
                bolt.setVisualOnly(true); // без урона, чтобы не убить новых NPC
                b.level.addFreshEntity(bolt);
            }
        }
        String message = b.tag.getString("message");
        if (!message.isBlank()) {
            b.level.getServer().getPlayerList().broadcastSystemMessage(Component.literal(message), false);
        }
        String command = b.tag.getString("command");
        if (!command.isBlank()) {
            b.level.getServer().getCommands().performPrefixedCommand(
                    b.level.getServer().createCommandSourceStack().withLevel(b.level)
                            .withPosition(new Vec3(b.x, b.y, b.z)).withPermission(2).withSuppressedOutput(),
                    command);
        }
        ResourceLocation effect = ResourceLocation.tryParse(b.tag.getString("effect").trim());
        if (effect != null && b.killer != null && b.killer.isAlive()) {
            BuiltInRegistries.MOB_EFFECT.getHolder(effect)
                    .ifPresent(holder -> b.killer.addEffect(new MobEffectInstance(holder, 200)));
        }
        spawn(b); // после взрыва, чтобы он не убил новых NPC
    }

    static CompoundTag storedEntity(ItemStack stack) {
        // Custom NPCs 1.21.1 хранит NPC в своём компоненте soulstone_data
        for (String name : new String[]{"minecraft:soulstone_data", "customnpcs:soulstone_data"}) {
            var type = BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.parse(name));
            if (type != null && (Object) stack.get(type) instanceof CustomData data) {
                return data.copyTag().getCompound("Entity");
            }
        }
        return new CompoundTag();
    }

    static NonNullList<ItemStack> loadCrystals(Entity npc) {
        NonNullList<ItemStack> list = NonNullList.withSize(DeathMenu.MAX, ItemStack.EMPTY);
        CompoundTag saved = npc.getPersistentData().getCompound(CRYSTAL);
        if (saved.contains("id")) { // старый формат: один кристалл
            list.set(0, ItemStack.parseOptional(npc.registryAccess(), saved));
        } else {
            ContainerHelper.loadAllItems(saved, list, npc.registryAccess());
        }
        return list;
    }

    // одна клетка = один NPC
    private static void spawn(Boom b) {
        int count = Math.max(1, Math.min(DeathMenu.MAX, b.tag.getInt("count")));
        for (int i = 0; i < count; i++) {
            CompoundTag stored = storedEntity(b.crystals.get(i));
            if (stored.isEmpty()) continue;
            CompoundTag copy = stored.copy();
            copy.remove("UUID");
            // убираем вложенные настройки, чтобы не было бесконечной цепочки
            CompoundTag extra = copy.getCompound("NeoForgeData");
            extra.remove(KEY);
            extra.remove(CRYSTAL);
            extra.remove(DONE);
            double x = b.x + b.level.random.nextDouble() * 3 - 1.5;
            double z = b.z + b.level.random.nextDouble() * 3 - 1.5;
            copy.putIntArray("StartPosNew", new int[]{Mth.floor(x), Mth.floor(b.y), Mth.floor(z)});
            EntityType.create(copy, b.level).ifPresent(npc -> {
                npc.moveTo(x, b.y, z, b.level.random.nextFloat() * 360, 0);
                if (npc instanceof LivingEntity living) living.setHealth(living.getMaxHealth());
                b.level.addFreshEntity(npc);
            });
        }
    }
}
