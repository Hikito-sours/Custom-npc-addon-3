package npcdeath;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

// Для каждой части 9 чисел: 0-2 размер, 3-5 сдвиг, 6-8 поворот в градусах
public record ModelData(int id, CompoundTag data) implements CustomPacketPayload {
    public static final String[] PARTS = {"head", "body", "rightArm", "leftArm", "rightLeg", "leftLeg"};
    public static final Type<ModelData> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath("npcdeath", "model"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ModelData> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ModelData::id,
            ByteBufCodecs.COMPOUND_TAG, ModelData::data,
            ModelData::new);

    @Override
    public Type<ModelData> type() {
        return TYPE;
    }
}
