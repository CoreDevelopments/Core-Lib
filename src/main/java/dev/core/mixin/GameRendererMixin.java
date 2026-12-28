package dev.core.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import dev.core.impl.imgui.ImGuiLayer;

/** Draws the Dear ImGui overlay after Minecraft finished a frame. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@Inject(method = "render", at = @At("RETURN"))
	private void corelib$renderImGui(DeltaTracker delta, boolean renderLevel, CallbackInfo info) {
		ImGuiLayer.render(minecraft, delta);
	}
}
