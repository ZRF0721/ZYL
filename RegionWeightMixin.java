package com.bwgratio.mixin;

import com.bwgratio.core.RatioEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 拦截 TerraBlender 的 {@code terrablender.api.Region#getWeight()}，返回按比例换算后的权重。
 *
 * <p>TerraBlender 只在 {@code InitialLayer} 构造时读一次权重（每个存档进入时），
 * 所以这里不需要考虑每区块的性能问题。
 *
 * <p>{@code remap = false}：目标是 mod 的类，不参与 Minecraft 混淆映射；
 * {@code targets} 用字符串写，避免编译期依赖 TerraBlender。
 */
@Mixin(targets = "terrablender.api.Region", remap = false)
public abstract class RegionWeightMixin {

	@Inject(method = "getWeight", at = @At("HEAD"), cancellable = true, remap = false)
	private void bwgterrainratio$overrideWeight(CallbackInfoReturnable<Integer> callback) {
		callback.setReturnValue(RatioEngine.effectiveWeight(this));
	}
}
