package dev.core.impl.imgui;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;

import imgui.ImFont;
import imgui.ImFontAtlas;
import imgui.ImFontConfig;
import imgui.ImFontGlyphRangesBuilder;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.ImGuiStyle;
import imgui.flag.ImGuiConfigFlags;
import imgui.gl3.ImGuiImplGl3;
import imgui.glfw.ImGuiImplGlfw;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.core.impl.notify.ToastRenderer;

/**
 * Owns the Dear ImGui context, the bundled Poppins fonts and the frame
 * boundary. {@code GameRendererMixin} calls {@link #render(Minecraft, DeltaTracker)}
 * after Minecraft finishes each frame.
 *
 * <p>imgui-java 1.90 bakes fonts at fixed pixel sizes, so every weight is baked
 * once for a ladder of sizes and callers ask for the nearest one. This keeps
 * text crisp at any window size and UI scale while staying compatible with the
 * LWJGL version that Minecraft 1.21.11 ships.
 */
public final class ImGuiLayer {
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib");
	private static final ImGuiImplGlfw GLFW = new ImGuiImplGlfw();
	private static final ImGuiImplGl3 GL3 = new ImGuiImplGl3();
	private static final List<byte[]> FONT_DATA = new ArrayList<>();

	/** Baked pixel sizes shared by all weights. */
	private static final int[] SIZES = {10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 22, 24, 26, 28, 31, 34, 38, 42, 47, 52};
	private static final String[] FONT_FILES = {
		"/assets/core-lib/fonts/Poppins-Regular.ttf",
		"/assets/core-lib/fonts/Poppins-Medium.ttf",
		"/assets/core-lib/fonts/Poppins-Bold.ttf"
	};

	private static final ImFont[][] FONTS = new ImFont[FontWeight.values().length][];
	private static ImFont fallbackFont;
	private static boolean initialized;
	private static boolean warmedUp;
	private static boolean failed;

	private ImGuiLayer() {
	}

	public static boolean isReady() {
		return initialized && !failed;
	}

	/** @return the baked font of this weight nearest to {@code px} pixels */
	public static ImFont font(FontWeight weight, float px) {
		ImFont[] fonts = FONTS[Math.max(0, Math.min(FONTS.length - 1, weight.ordinal()))];

		if (fonts == null) {
			return fallbackFont;
		}

		ImFont font = fonts[nearestIndex(px)];
		return font != null ? font : fallbackFont;
	}

	/** @return the pixel size of the font that {@link #font(FontWeight, float)} picks */
	public static float bakedSize(float px) {
		return SIZES[nearestIndex(px)];
	}

	public static void pushFont(FontWeight weight, float px) {
		ImFont font = font(weight, px);

		if (font != null) {
			ImGui.pushFont(font);
		}
	}

	public static void popFont() {
		ImGui.popFont();
	}

	private static int nearestIndex(float px) {
		int best = 0;
		float bestDiff = Float.MAX_VALUE;

		for (int i = 0; i < SIZES.length; i++) {
			float diff = Math.abs(SIZES[i] - px);

			if (diff < bestDiff) {
				bestDiff = diff;
				best = i;
			}
		}

		return best;
	}

	/**
	 * Prepares everything the overlay needs on the GPU: the ImGui context, the
	 * baked fonts, the render backend, its shaders and the font texture. The
	 * title screen calls this once so the first menu open does not stall the
	 * render thread. Safe to call more than once.
	 */
	public static void warmUp() {
		if (warmedUp) {
			return;
		}

		if (!ensureInitialized()) {
			return;
		}

		try {
			long startedNanos = System.nanoTime();
			// The OpenGL3 backend compiles its shaders and builds and uploads the font atlas lazily on
			// its first newFrame(). Run one empty frame here so that work happens now, on the title screen.
			GL3.newFrame();
			GLFW.newFrame();
			ImGui.newFrame();
			ImGui.render();
			warmedUp = true;
			LOGGER.info("Dear ImGui shaders and font texture ready ({} ms)", (System.nanoTime() - startedNanos) / 1_000_000L);
		} catch (Throwable throwable) {
			failed = true;
			LOGGER.error("Dear ImGui could not warm up; Core Lib falls back to no overlay", throwable);
		}
	}

	/** Lazily creates the ImGui context on the render thread and warms the backend. */
	public static boolean ensureInitialized() {
		if (initialized) {
			return true;
		}

		if (failed) {
			return false;
		}

		try {
			long startedNanos = System.nanoTime();
			Minecraft minecraft = Minecraft.getInstance();

			if (minecraft == null || minecraft.getWindow() == null || minecraft.getWindow().handle() == 0L) {
				return false;
			}

			ImGui.createContext();
			ImGuiIO io = ImGui.getIO();
			io.setIniFilename(null);
			io.setConfigFlags(ImGuiConfigFlags.NoMouseCursorChange);
			loadFonts(io);
			ImGuiStyle style = ImGui.getStyle();
			style.setWindowPadding(0.0F, 0.0F);
			style.setFramePadding(0.0F, 0.0F);
			style.setItemSpacing(0.0F, 0.0F);
			style.setItemInnerSpacing(0.0F, 0.0F);
			style.setWindowBorderSize(0.0F);
			style.setFrameBorderSize(0.0F);
			style.setWindowRounding(0.0F);
			style.setPopupBorderSize(0.0F);
			style.setPopupRounding(0.0F);

			// ImGui chains its GLFW callbacks to Minecraft's callbacks for the main
			// window, so keyboard and mouse input keep reaching the game.
			if (!GLFW.init(minecraft.getWindow().handle(), true)) {
				throw new IllegalStateException("ImGui GLFW backend failed to initialise");
			}

			if (!GL3.init()) {
				throw new IllegalStateException("ImGui OpenGL3 backend failed to initialise");
			}

			initialized = true;
			LOGGER.info("Dear ImGui overlay ready (imgui-java 1.90.0, {} baked fonts, {} ms)", FONT_DATA.size() * SIZES.length, (System.nanoTime() - startedNanos) / 1_000_000L);
			return true;
		} catch (Throwable throwable) {
			failed = true;
			LOGGER.error("Dear ImGui could not start; Core Lib falls back to no overlay", throwable);
			return false;
		}
	}

	private static void loadFonts(ImGuiIO io) {
		ImFontAtlas atlas = io.getFonts();
		atlas.setTexDesiredWidth(2048);
		ImFontGlyphRangesBuilder builder = new ImFontGlyphRangesBuilder();
		builder.addRanges(atlas.getGlyphRangesDefault());
		builder.addText("\u2022\u2014\u2013\u2026\u00b7\u2192\u2713\u00d7\u25cf\u25cb");
		short[] glyphRanges = builder.buildRanges();

		for (int weight = 0; weight < FONT_FILES.length; weight++) {
			byte[] data = readResource(FONT_FILES[weight]);

			if (data == null) {
				continue;
			}

			FONT_DATA.add(data);
			ImFont[] fonts = new ImFont[SIZES.length];

			for (int i = 0; i < SIZES.length; i++) {
				try {
					ImFontConfig config = new ImFontConfig();
					config.setGlyphRanges(glyphRanges);

					try {
						fonts[i] = atlas.addFontFromMemoryTTF(data, SIZES[i], config);
					} finally {
						config.destroy();
					}
				} catch (Throwable throwable) {
					LOGGER.warn("Could not bake {} at {}px", FONT_FILES[weight], SIZES[i], throwable);
				}
			}

			FONTS[weight] = fonts;
		}

		try {
			fallbackFont = atlas.addFontDefault();
		} catch (Throwable throwable) {
			LOGGER.warn("Could not add the default ImGui font", throwable);
		}

		if (FONTS[FontWeight.REGULAR.ordinal()] == null || FONTS[FontWeight.REGULAR.ordinal()][4] == null) {
			LOGGER.warn("Poppins fonts are missing, using the ImGui default font");
		}
	}

	private static byte[] readResource(String resource) {
		try (InputStream stream = ImGuiLayer.class.getResourceAsStream(resource)) {
			if (stream == null) {
				LOGGER.warn("Font resource {} is missing", resource);
				return null;
			}

			return stream.readAllBytes();
		} catch (Throwable throwable) {
			LOGGER.warn("Could not read font {}", resource, throwable);
			return null;
		}
	}

	/**
	 * Runs one ImGui frame when a Core Lib screen is open or a toast is visible.
	 * Safe to call every frame: it returns immediately when there is nothing to draw.
	 */
	public static void render(Minecraft minecraft, DeltaTracker delta) {
		if (minecraft == null || failed) {
			return;
		}

		Screen screen = minecraft.screen;
		boolean screenOpen = screen instanceof ImGuiScreen;
		boolean toasts = ToastRenderer.isActive();

		if (!screenOpen && !toasts) {
			return;
		}

		if (!warmedUp) {
			warmUp();
		}

		if (!warmedUp || failed) {
			return;
		}

		try {
			RenderTarget framebuffer = minecraft.getMainRenderTarget();
			GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, ((GlTexture) framebuffer.getColorTexture()).getFbo(((GlDevice) RenderSystem.getDevice()).directStateAccess(), null));
			GL11C.glViewport(0, 0, framebuffer.width, framebuffer.height);

			GL3.newFrame();
			GLFW.newFrame();
			ImGui.newFrame();

			boolean ok = true;

			try {
				if (screenOpen) {
					((ImGuiScreen) screen).renderImGui(ImGui.getIO());
				}

				if (toasts) {
					ToastRenderer.render();
				}
			} catch (Throwable throwable) {
				ok = false;
				LOGGER.error("Core Lib ImGui frame failed", throwable);
			}

			if (ok) {
				ImGui.render();
				GL3.renderDrawData(ImGui.getDrawData());
			}
		} catch (Throwable throwable) {
			failed = true;
			LOGGER.error("Core Lib ImGui overlay stopped after an error", throwable);
		} finally {
			try {
				GlStateManager._glBindFramebuffer(GL30C.GL_FRAMEBUFFER, 0);
			} catch (Throwable ignored) {
			}
		}
	}

	/** Releases the ImGui context. Called from {@code MinecraftMixin} on shutdown. */
	public static void dispose() {
		if (!initialized) {
			return;
		}

		try {
			GL3.shutdown();
			GLFW.shutdown();
			ImGui.destroyContext();
		} catch (Throwable throwable) {
			LOGGER.warn("Error while shutting down Dear ImGui", throwable);
		} finally {
			initialized = false;
			warmedUp = false;
		}
	}
}
