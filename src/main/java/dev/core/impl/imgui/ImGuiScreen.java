package dev.core.impl.imgui;

import imgui.ImGuiIO;

/** A Minecraft screen whose interface is drawn by Dear ImGui. */
@FunctionalInterface
public interface ImGuiScreen {
	/**
	 * Draws the screen. Called once per frame inside an active ImGui frame,
	 * after the blurred Minecraft background has been rendered.
	 *
	 * @param io the ImGui IO state
	 */
	void renderImGui(ImGuiIO io);
}
