package npcdeath.mixin;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import npcdeath.ModelData;
import npcdeath.NpcDeath;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;
import java.util.Map;

@Mixin(HumanoidModel.class)
public class HumanoidModelMixin {
    // исходные значения частей: модель общая для всех NPC, их надо возвращать
    @Unique
    private final Map<ModelPart, float[]> npcdeath$saved = new IdentityHashMap<>();

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
    private void npcdeath$restore(LivingEntity entity, float a, float b, float c, float d, float e, CallbackInfo ci) {
        npcdeath$saved.forEach((p, v) -> {
            p.xScale = v[0];
            p.yScale = v[1];
            p.zScale = v[2];
            p.x = v[3];
            p.y = v[4];
            p.z = v[5];
            p.xRot = v[6];
            p.yRot = v[7];
            p.zRot = v[8];
        });
        npcdeath$saved.clear();
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void npcdeath$apply(LivingEntity entity, float a, float b, float c, float d, float e, CallbackInfo ci) {
        CompoundTag data = entity.getPersistentData().getCompound(NpcDeath.MODEL);
        if (data.isEmpty()) return;
        HumanoidModel<?> model = (HumanoidModel<?>) (Object) this;
        ModelPart[] parts = {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        for (int i = 0; i < parts.length; i++) {
            npcdeath$change(parts[i], data, ModelData.PARTS[i]);
        }
        npcdeath$change(model.hat, data, ModelData.PARTS[0]);
    }

    @Unique
    private void npcdeath$change(ModelPart p, CompoundTag data, String name) {
        if (!data.contains(name + 0)) return;
        npcdeath$saved.put(p, new float[]{p.xScale, p.yScale, p.zScale, p.x, p.y, p.z, p.xRot, p.yRot, p.zRot});
        p.xScale *= (float) data.getDouble(name + 0);
        p.yScale *= (float) data.getDouble(name + 1);
        p.zScale *= (float) data.getDouble(name + 2);
        p.x += (float) data.getDouble(name + 3);
        p.y += (float) data.getDouble(name + 4);
        p.z += (float) data.getDouble(name + 5);
        p.xRot += (float) Math.toRadians(data.getDouble(name + 6));
        p.yRot += (float) Math.toRadians(data.getDouble(name + 7));
        p.zRot += (float) Math.toRadians(data.getDouble(name + 8));
    }
}
