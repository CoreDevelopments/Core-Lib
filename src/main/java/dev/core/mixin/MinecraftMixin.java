package dev.core.mixin;

import net.minecraft.client.Minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.core.impl.imgui.ImGuiLayer;

/** Releases the Dear ImGui context before Minecraft shuts down. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Inject(method = "close", at = @At("HEAD"))
	private void corelib$disposeImGui(CallbackInfo info) {
		ImGuiLayer.dispose();
	}
}
