package dev.core.impl.ui;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import imgui.ImDrawList;
import imgui.ImGui;
import imgui.ImGuiIO;
import imgui.flag.ImGuiButtonFlags;
import imgui.flag.ImGuiCol;
import imgui.flag.ImGuiCond;
import imgui.flag.ImGuiKey;
import imgui.flag.ImGuiStyleVar;
import imgui.flag.ImGuiWindowFlags;
import imgui.type.ImString;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.core.api.CoreLib;
import dev.core.api.config.Config;
import dev.core.api.config.Setting;
import dev.core.api.config.SettingSpec;
import dev.core.api.config.SettingType;
import dev.core.api.hud.Hud;
import dev.core.api.keybind.Bind;
import dev.core.api.keybind.Keybind;
import dev.core.api.module.Module;
import dev.core.api.module.ModuleDescriptor;
import dev.core.api.module.ModuleStatus;
import dev.core.api.notify.NotificationType;
import dev.core.api.notify.Notifier;
import dev.core.api.profile.Profiles;
import dev.core.api.social.Social;
import dev.core.api.theme.GlassStyle;
import dev.core.api.theme.Theme;
import dev.core.impl.CoreLibImpl;
import dev.core.impl.hud.HudManagerImpl;
import dev.core.impl.imgui.FontWeight;
import dev.core.impl.imgui.ImGuiLayer;
import dev.core.impl.imgui.ImGuiScreen;
import dev.core.impl.imgui.UiPainter;
import dev.core.impl.changelog.ChangelogManager;
import dev.core.impl.util.Io;

/**
 * The Core Lib interface, drawn with Dear ImGui over Minecraft's blurred
 * background. One screen holds the left sidebar, the page header, the All Mods grid, module settings
 * and the Core Lib pages; the HUD editor is a layout mode of the same screen.
 */
public final class CoreLibScreen extends Screen implements ImGuiScreen {
	public enum Tab {
		MODULES,
		KEYS,
		SOCIAL,
		PROFILES,
		APPEARANCE,
		SETTINGS,
		CHANGELOG,
		HUD
	}

	private record GeneralRow(String label, int icon, Tab tab) {
	}

	private static final List<GeneralRow> GENERAL_ROWS = List.of(
		new GeneralRow("Appearance", Icons.PALETTE, Tab.APPEARANCE),
		new GeneralRow("Settings", Icons.SLIDERS, Tab.SETTINGS),
		new GeneralRow("Keybinds", Icons.KEYBOARD, Tab.KEYS),
		new GeneralRow("HUD", Icons.MONITOR, Tab.HUD),
		new GeneralRow("Social", Icons.USERS, Tab.SOCIAL),
		new GeneralRow("Profiles", Icons.BOOKMARK, Tab.PROFILES),
		new GeneralRow("Changelog", Icons.HISTORY, Tab.CHANGELOG)
	);

	private static final int BTN_GHOST = 0;
	private static final int BTN_PRIMARY = 1;
	private static final int BTN_SOFT = 2;
	private static final int BTN_SUBTLE = 3;
	private static final int BTN_DANGER = 4;
	private static final Logger LOGGER = LoggerFactory.getLogger("CoreLib/UI");

	/** Discord brand blurple, used by the temporary Discord button in the sidebar footer. */
	private static final int DISCORD_BLUE = 0xFF5865F2;
	/** Temporary Discord button target; replace with the server invite link when it is ready. */
	private static final String DISCORD_URL = "https://discord.com/";

	/** Logical size of the rounded glass shell. It is centred in the view and shrinks to fit smaller windows. */
	private static final float SHELL_W = 1080.0F;
	private static final float SHELL_H = 700.0F;

	/** Padding around a colour editor that drops down inside a row or panel, in base pixels. */
	private static final float INLINE_EDITOR_GAP = 12.0F;
	private static final float INLINE_EDITOR_PAD = 6.0F;
	private static final float INLINE_EDITOR_BOTTOM = 14.0F;
	private static final String ACCENT_EDITOR_ID = "cp_accent";

	private final @Nullable Screen parent;
	private Tab tab;
	private @Nullable String selectedModule;
	private boolean hudEditorOpen;

	// Per-frame state
	private Theme theme = Theme.fallback();
	private UiPalette pal = new UiPalette(theme);
	private float uiW = 1600.0F;
	private float uiH = 900.0F;
	private float s = 1.0F;
	private float fs = 1.0F;
	private float mouseX;
	private float mouseY;
	private ImDrawList dl;
	private float contentX;
	private float contentY;
	private float contentW;
	private float contentH;
	private boolean windowHovered;
	private float frameDt = 0.016F;

	// Entry animation and page transition
	private final long openAtNanos = System.nanoTime();
	private long pageEnterAtNanos = System.nanoTime() + 70_000_000L;
	private boolean openReady;
	private boolean contentReady;
	private boolean contentPhase;
	private float frameAlpha = 1.0F;
	private float openEase = 1.0F;
	private float contentEase = 1.0F;
	private float contentAlpha = 1.0F;
	private float contentClock = 1.0F;

	// Scrolling
	private float scroll;
	private float scrollTarget;
	private int homeFilter;
	private float lastMaxScroll;
	private float sideScroll;
	private float sideScrollTarget;
	private String sideRevealKey = "";
	private float sideRevealHeight = -1.0F;

	// Search and inputs
	private final ImString search = new ImString(128);
	private String lastPageKey = "";
	private final Map<String, ImString> textBuffers = new HashMap<>();
	private String activeTextKey = "";

	// Keybind capture
	private @Nullable Keybind capturingBind;
	private long captureArmedAt;

	// Popups (drawn inside the window, above the page content)
	private @Nullable ColorEditor colorEditor;
	private final Map<String, Integer> colorResetDefaults = new HashMap<>();
	private @Nullable ListEditor listEditor;
	private @Nullable PopupState activePopup;
	private @Nullable OverlayContent pendingOverlay;
	private boolean inPopupLayer;
	private boolean suppressHits;
	private boolean closeOverlayAfterDraw;
	private boolean popupInsideShell;
	private float shellX;
	private float shellY;
	private float shellW;
	private float shellH;

	// HUD editor
	private @Nullable Hud.Widget hudSelected;
	private @Nullable Hud.Widget hudDragging;
	private int hudDragStartX;
	private int hudDragStartY;
	private float hudDragMouseX;
	private float hudDragMouseY;
	private final int[] hudScratch = new int[2];

	// Two-step confirm for reset all
	private boolean resetAllArmed;

	// Page input state
	private final ImString socialName = new ImString(32);
	private String socialListId = Social.FRIEND_LIST;
	private final ImString socialNewList = new ImString(32);
	private boolean socialCreatingTeam;
	private boolean socialFocusTeamInput;
	private boolean socialAdding;
	private final ImString profileName = new ImString(48);
	private String profileModuleId = "";
	private final ImString moduleProfileName = new ImString(48);

	public CoreLibScreen(@Nullable Screen parent, Tab tab) {
		this(parent, tab, null);
	}

	public CoreLibScreen(@Nullable Screen parent, String moduleId) {
		this(parent, Tab.MODULES, moduleId);
	}

	private CoreLibScreen(@Nullable Screen parent, Tab tab, @Nullable String moduleId) {
		super(Component.literal("Core Lib"));
		this.parent = parent;
		this.tab = tab == null ? Tab.MODULES : tab;
		this.selectedModule = moduleId;
	}

	// ------------------------------------------------------------------
	// Public navigation
	// ------------------------------------------------------------------

	public void focusMenu() {
		go(Tab.MODULES, null);
	}

	public void openModule(String moduleId) {
		if (moduleId == null || !CoreLib.modules().isRegistered(moduleId)) {
			return;
		}

		go(Tab.MODULES, moduleId);
	}

	public void openPage(Tab page) {
		go(page == null ? Tab.MODULES : page, null);
	}

	/** Opens the HUD drag editor directly. */
	public void openHudEditor() {
		go(Tab.HUD, null);
		enterHud();
	}

	private void go(Tab newTab, @Nullable String moduleId) {
		if (hudEditorOpen) {
			leaveHud();
		}

		Tab oldTab = tab;
		String oldModule = selectedModule;
		tab = newTab == null ? Tab.MODULES : newTab;
		selectedModule = moduleId;

		if (oldTab != tab || !Objects.equals(oldModule, moduleId)) {
			scroll = 0.0F;
			scrollTarget = 0.0F;
			lastMaxScroll = 0.0F;
			search.set("");
			closePopup();
			closeColorEditor();
			pageEnterAtNanos = System.nanoTime() + 40_000_000L;
		}

		endCapture();
	}

	private void enterHud() {
		CoreLibImpl impl = CoreLibImpl.get();

		if (impl != null) {
			impl.hudManager().setEditorOpen(true);
		}

		hudEditorOpen = true;
		hudSelected = null;
		hudDragging = null;
		closePopup();
		closeColorEditor();
	}

	private void leaveHud() {
		CoreLibImpl impl = CoreLibImpl.get();

		if (impl != null) {
			impl.hudManager().setEditorOpen(false);

			if (hudDragging != null || hudSelected != null) {
				impl.hudManager().save();
			}
		}

		hudDragging = null;
		hudSelected = null;
		hudEditorOpen = false;
		closePopup();
		closeColorEditor();
	}

	private void finishHud() {
		CoreLibImpl impl = CoreLibImpl.get();

		if (impl != null) {
			impl.hudManager().save();
		}

		leaveHud();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		if (hudEditorOpen) {
			leaveHud();
		}

		endCapture();
		closeColorEditor();

		if (minecraft != null) {
			minecraft.setScreen(parent);
		}
	}

	@Override
	public void removed() {
		if (hudEditorOpen) {
			leaveHud();
		}

		endCapture();
		closeColorEditor();
		super.removed();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (capturingBind != null) {
			if (Util.getMillis() < captureArmedAt) {
				return true;
			}

			int key = event.key();

			if (key == GLFW.GLFW_KEY_ESCAPE) {
				endCapture();
				return true;
			}

			if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
				capturingBind.setBind(Bind.UNBOUND);
				endCapture();
				return true;
			}

			if (key > 0) {
				int modifiers = event.modifiers() & (Bind.MOD_SHIFT | Bind.MOD_CTRL | Bind.MOD_ALT | Bind.MOD_SUPER);
				capturingBind.setBind(Bind.key(key, modifiers).normalized());
				endCapture();
			}

			return true;
		}

		if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
			// An open in-window popup closes first; the screen stays open.
			if (activePopup != null) {
				closePopup();
				return true;
			}

			// An inline colour editor closes next, before the menu itself.
			if (colorEditor != null) {
				closeColorEditor();
				return true;
			}

			if (hudEditorOpen) {
				finishHud();
			} else {
				onClose();
			}

			return true;
		}

		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (capturingBind != null) {
			if (Util.getMillis() >= captureArmedAt) {
				int button = event.button();

				if (button >= 0 && button <= 2) {
					int modifiers = event.modifiers() & (Bind.MOD_SHIFT | Bind.MOD_CTRL | Bind.MOD_ALT | Bind.MOD_SUPER);
					capturingBind.setBind(Bind.mouse(button, modifiers));
					endCapture();
				}
			}

			return true;
		}

		return super.mouseClicked(event, doubleClick);
	}

	private void beginCapture(Keybind bind) {
		if (bind == null) {
			return;
		}

		capturingBind = bind;
		captureArmedAt = Util.getMillis() + 180L;
		CoreLib.keybinds().setCapturing(bind);
	}

	private void endCapture() {
		if (capturingBind != null) {
			capturingBind = null;
			CoreLib.keybinds().setCapturing(null);
		}
	}

	// ------------------------------------------------------------------
	// Background (Minecraft renders this before the ImGui overlay)
	// ------------------------------------------------------------------

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		if (minecraft == null) {
			return;
		}

		Theme active = CoreLib.themes().current();

		if (tab == Tab.HUD && hudEditorOpen) {
			graphics.fillGradient(0, 0, width, height, UiPainter.rgba(12, 10, 26, 0.12F), UiPainter.rgba(12, 10, 26, 0.34F));
			int step = 32;
			int gridColor = UiPainter.alpha(active.textDim(), 0.10F);
			int gridStrong = UiPainter.alpha(active.textDim(), 0.16F);

			for (int gx = step; gx < width; gx += step) {
				graphics.fill(gx, 0, gx + 1, height, gx % (step * 4) == 0 ? gridStrong : gridColor);
			}

			for (int gy = step; gy < height; gy += step) {
				graphics.fill(0, gy, width, gy + 1, gy % (step * 4) == 0 ? gridStrong : gridColor);
			}

			int vw = minecraft.getWindow().getGuiScaledWidth();
			int vh = minecraft.getWindow().getGuiScaledHeight();

			for (Hud.Widget widget : CoreLib.hud().widgets()) {
				HudManagerImpl.positionOf(widget, vw, vh, hudScratch);
				int wx = hudScratch[0];
				int wy = hudScratch[1];
				boolean moduleOn = widget.moduleId().equals("corelib") || CoreLib.isEnabled(widget.moduleId());

				if (moduleOn && widget.visible()) {
					CoreLib.hud().renderWidget(graphics, minecraft.font, widget, wx, wy);
				} else {
					graphics.drawString(minecraft.font, widget.label(), wx, wy, UiPainter.withAlpha(active.textDim(), 0.85F), false);
				}
			}

			return;
		}

		if (minecraft.level == null) {
			try {
				this.renderPanorama(graphics, partialTick);
			} catch (Throwable ignored) {
			}
		}

		try {
			this.renderBlurredBackground(graphics);
		} catch (IllegalStateException ignored) {
			// The frame already started a blur pass.
		}

		boolean light = active.light();
		int top;
		int bottom;

		if (light) {
			top = UiPainter.withAlpha(active.background(), 0.18F);
			bottom = UiPainter.withAlpha(UiPainter.darken(active.background(), 0.30F), 0.46F);
		} else {
			top = UiPainter.withAlpha(UiPainter.mix(active.background(), 0xFF000000, 0.30F), 0.34F);
			bottom = UiPainter.withAlpha(UiPainter.mix(active.background(), 0xFF000000, 0.55F), 0.66F);
		}

		// The dark wash fades in with the menu.
		float bgT = UiPainter.clamp((float) ((System.nanoTime() - openAtNanos) / 1.0e9 / 0.5));
		float bgA = UiPainter.smooth(bgT);
		graphics.fillGradient(0, 0, width, height, UiPainter.alpha(top, bgA), UiPainter.alpha(bottom, bgA));
	}

	// ------------------------------------------------------------------
	// ImGui frame
	// ------------------------------------------------------------------

	@Override
	public void renderImGui(ImGuiIO io) {
		if (!ImGuiLayer.isReady() || minecraft == null) {
			return;
		}

		theme = CoreLib.themes().current();
		pal = new UiPalette(theme, CoreLib.themes().glass());
		uiW = io.getDisplaySizeX();
		uiH = io.getDisplaySizeY();
		mouseX = io.getMousePosX();
		mouseY = io.getMousePosY();
		frameDt = Math.min(0.1F, Math.max(0.001F, io.getDeltaTime()));
		s = UiPainter.clamp(Math.min(uiW / 1500.0F, uiH / 840.0F), 0.75F, 2.6F) * theme.uiScale();
		fs = theme.fontScale();

		// Opening motion: the shell rises and fades in, the page content follows a beat later.
		// The HUD editor overlay draws at once, so it skips the fade and is ready immediately.
		long nowNanos = System.nanoTime();
		float openT = (float) Math.max(0.0, Math.min(1.0, (nowNanos - openAtNanos) / 1.0e9 / 0.55));
		openEase = UiPainter.easeOut(openT);
		float openAlpha = UiPainter.smooth(UiPainter.clamp(openT * 1.8F));
		contentClock = (float) ((nowNanos - pageEnterAtNanos) / 1.0e9);
		float contentT = UiPainter.clamp(contentClock / 0.46F);
		contentEase = UiPainter.easeOut(contentT);
		contentAlpha = UiPainter.smooth(UiPainter.clamp(contentT * 1.7F));
		boolean overlayMode = tab == Tab.HUD && hudEditorOpen;
		openReady = overlayMode || openT >= 1.0F;
		contentReady = overlayMode || contentT >= 1.0F;
		frameAlpha = overlayMode ? 1.0F : openAlpha;

		String pageKey = tab.name() + "|" + (selectedModule == null ? "" : selectedModule);

		if (!pageKey.equals(lastPageKey)) {
			lastPageKey = pageKey;
			scroll = 0.0F;
			scrollTarget = 0.0F;
			lastMaxScroll = 0.0F;
			resetAllArmed = false;
			closePopup();
			closeColorEditor();
		}

		inPopupLayer = false;
		suppressHits = false;
		pendingOverlay = null;
		closeOverlayAfterDraw = false;
		popupInsideShell = false;
		contentPhase = false;

		if (activePopup != null) {
			boolean clicked = ImGui.isMouseClicked(0) || ImGui.isMouseClicked(1);
			boolean inside = mouseIn(activePopup.x, activePopup.y, activePopup.w, activePopup.h + px(16.0F));
			boolean wheel = ImGui.getIO().getMouseWheel() != 0.0F;

			if ((clicked && !inside) || wheel) {
				closePopup();
				suppressHits = true;
			}
		}

		int flags = ImGuiWindowFlags.NoTitleBar | ImGuiWindowFlags.NoResize | ImGuiWindowFlags.NoMove | ImGuiWindowFlags.NoCollapse
			| ImGuiWindowFlags.NoSavedSettings | ImGuiWindowFlags.NoBringToFrontOnFocus | ImGuiWindowFlags.NoNavFocus
			| ImGuiWindowFlags.NoScrollbar | ImGuiWindowFlags.NoScrollWithMouse | ImGuiWindowFlags.NoBackground
			| ImGuiWindowFlags.NoFocusOnAppearing;

		ImGui.setNextWindowPos(0.0F, 0.0F, ImGuiCond.Always);
		ImGui.setNextWindowSize(uiW, uiH, ImGuiCond.Always);
		UiPainter.setMasterAlpha(frameAlpha);
		ImGui.pushStyleVar(ImGuiStyleVar.WindowPadding, 0.0F, 0.0F);
		ImGui.begin("##corelib_window", flags);

		try {
			dl = ImGui.getWindowDrawList();
			// Rows and cards under an open popup keep their normal colors, and nothing hovers in.
			windowHovered = ImGui.isWindowHovered() && activePopup == null && !suppressHits && openReady;

			if (tab == Tab.HUD && hudEditorOpen) {
				renderHudOverlay();
			} else {
				renderChrome();
			}

			drawActivePopup();
		} finally {
			UiPainter.setMasterAlpha(1.0F);
			contentPhase = false;
			ImGui.end();
			ImGui.popStyleVar();
		}
	}

	// ------------------------------------------------------------------
	// Chrome: rounded glass shell, left sidebar, header, content area
	// ------------------------------------------------------------------

	private void renderChrome() {
		// The shell is a fixed-size window centred in the view, with the blurred game visible around it.
		// It shrinks to fit windows smaller than the design size.
		float margin = px(20.0F);
		float winW = Math.min(px(SHELL_W), Math.max(1.0F, uiW - margin * 2.0F));
		float winH = Math.min(px(SHELL_H), Math.max(1.0F, uiH - margin * 2.0F));
		float winX = (uiW - winW) * 0.5F;
		float winY = (uiH - winH) * 0.5F;

		// Entry motion: the window rises a few pixels and settles into place.
		float k = 0.972F + 0.028F * openEase;
		float centerX = uiW * 0.5F;
		float centerY = uiH * 0.5F;
		winX = centerX + (winX - centerX) * k;
		winY = centerY + (winY - centerY) * k + (1.0F - openEase) * px(22.0F);
		winW *= k;
		winH *= k;
		shellX = winX;
		shellY = winY;
		shellW = winW;
		shellH = winH;
		popupInsideShell = true;
		float wr = winR();

		// Rounded glass shell with a soft shadow and a top highlight.
		UiPainter.shadow(dl, winX, winY, winW, winH, wr, pal.shadow, px(16.0F), px(7.0F));
		UiPainter.rect(dl, winX, winY, winW, winH, wr, pal.outerFill);
		UiPainter.rect(dl, winX + wr * 0.6F, winY + px(1.0F), winW - wr * 1.2F, px(1.0F), px(0.5F), pal.outerHighlight);
		UiPainter.rectOutline(dl, winX + px(0.75F), winY + px(0.75F), winW - px(1.5F), winH - px(1.5F), Math.max(0.0F, wr - px(0.75F)), pal.outerBorder, px(1.4F));

		// Left sidebar panel, then the page area to its right.
		float pad = px(14.0F);
		float sideW = Math.min(px(238.0F), winW * 0.30F);
		float sideX = winX + pad;
		float sideY = winY + pad;
		float sideH = winH - pad * 2.0F;
		float mainX = sideX + sideW + px(22.0F);
		float mainY = winY + px(22.0F);
		float mainW = winX + winW - px(24.0F) - mainX;
		float mainBottom = winY + winH - px(14.0F);

		contentPhase = false;
		renderSidebar(sideX, sideY, sideW, sideH);

		float contentTop = renderHeader(mainX, mainY, mainW);

		contentX = mainX;
		contentY = contentTop;
		contentW = mainW;
		contentH = mainBottom - contentTop;

		boolean insideContent = mouseIn(contentX, contentY, contentW, contentH);

		if (windowHovered && insideContent) {
			float wheel = ImGui.getIO().getMouseWheel();

			if (wheel != 0.0F) {
				scrollTarget -= wheel * px(68.0F);
			}
		}

		scrollTarget = Math.max(0.0F, Math.min(lastMaxScroll, scrollTarget));
		float smoothing = 1.0F - (float) Math.exp(-frameDt * 16.0F * Math.max(0.25F, theme.animationSpeed()));
		scroll += (scrollTarget - scroll) * smoothing;

		if (Math.abs(scrollTarget - scroll) < 0.05F) {
			scroll = scrollTarget;
		}

		scroll = Math.max(0.0F, Math.min(lastMaxScroll, scroll));
		lastMaxScroll = 0.0F;

		dl.pushClipRect(contentX - px(2.0F), contentY, contentX + contentW + px(2.0F), contentY + contentH, true);
		float top = contentY - scroll + (1.0F - contentEase) * px(16.0F);
		UiPainter.setMasterAlpha(frameAlpha * contentAlpha);
		contentPhase = true;

		if (tab == Tab.MODULES) {
			if (selectedModule != null && CoreLib.modules().isRegistered(selectedModule)) {
				renderModulePage(top);
			} else {
				if (selectedModule != null) {
					selectedModule = null;
				}

				renderHomePage(top);
			}
		} else if (tab == Tab.KEYS) {
			renderKeysPage(top);
		} else if (tab == Tab.SOCIAL) {
			renderSocialPage(top);
		} else if (tab == Tab.PROFILES) {
			renderProfilesPage(top);
		} else if (tab == Tab.APPEARANCE) {
			renderAppearancePage(top);
		} else if (tab == Tab.SETTINGS) {
			renderSettingsPage(top);
		} else if (tab == Tab.CHANGELOG) {
			renderChangelogPage(top);
		} else if (tab == Tab.HUD) {
			renderHudPage(top);
		}

		dl.popClipRect();
		UiPainter.setMasterAlpha(frameAlpha);
		contentPhase = false;

		if (lastMaxScroll > 0.0F) {
			float trackX = contentX + contentW + px(6.0F);
			float trackY = contentY + px(6.0F);
			float trackH = contentH - px(12.0F);
			float thumbH = Math.max(px(38.0F), trackH * contentH / (contentH + lastMaxScroll));
			float thumbY = trackY + (trackH - thumbH) * (scroll / lastMaxScroll);
			boolean hovered = mouseIn(trackX - px(4.0F), contentY, px(14.0F), contentH);
			UiPainter.rect(dl, trackX, thumbY, px(5.0F), thumbH, px(2.5F), hovered ? pal.scrollbarHover : pal.scrollbar);
		}
	}

	// ------------------------------------------------------------------
	// Rounded shell sizes, sidebar, shared rounded frames
	// ------------------------------------------------------------------

	/** Corner radius of the outer window, set by the theme Corner Radius (0 to 24). */
	private float winR() {
		return Math.max(0.0F, Math.min(24.0F, theme.cornerRadius())) * s;
	}

	private float cardR() {
		return Math.min(px(22.0F), winR() * 0.9F);
	}

	private float panelR() {
		return Math.min(px(20.0F), winR() * 0.8F);
	}

	private float tileR() {
		return Math.min(px(18.0F), winR() * 0.72F);
	}

	private int moduleIndex(String id) {
		List<Module> all = CoreLib.modules().all();

		for (int i = 0; i < all.size(); i++) {
			if (all.get(i).id().equals(id)) {
				return i;
			}
		}

		return 0;
	}

	private void drawTileFrame(float x, float y, float w, float h, boolean hovered) {
		float r = tileR();
		UiPainter.rect(dl, x, y, w, h, r, hovered ? pal.cardHover : pal.rowFill);
		UiPainter.rectOutline(dl, x + px(0.5F), y + px(0.5F), w - px(1.0F), h - px(1.0F), Math.max(0.0F, r - px(0.5F)), hovered ? pal.cardHoverBorder : pal.rowBorder, px(1.1F));
	}

	/** Left sidebar: brand block, grouped page and module rows, and the footer with the Discord button. */
	private void renderSidebar(float x, float y, float w, float h) {
		float r = Math.min(px(22.0F), winR() * 0.9F);
		UiPainter.rect(dl, x, y, w, h, r, pal.rowAlt);
		UiPainter.rect(dl, x + r * 0.6F, y + px(1.0F), w - r * 1.2F, px(1.0F), px(0.5F), pal.outerHighlight);
		UiPainter.rectOutline(dl, x + px(0.6F), y + px(0.6F), w - px(1.2F), h - px(1.2F), Math.max(0.0F, r - px(0.6F)), pal.rowBorder, px(1.1F));

		float padX = px(12.0F);
		float innerX = x + padX;
		float innerW = w - padX * 2.0F;
		float innerTop = y + px(12.0F);
		float innerBottom = y + h - px(12.0F);

		// Brand block: rounded accent tile, name and installed version.
		float brandH = px(36.0F);
		boolean brandHovered = mouseIn(innerX, innerTop, innerW, brandH) && windowHovered;
		boolean brandClicked = hit("side#brand", innerX, innerTop, innerW, brandH);

		if (brandHovered) {
			UiPainter.rect(dl, innerX, innerTop, innerW, brandH, px(12.0F), pal.navHover);
		}

		float iconSize = px(32.0F);
		float iconX = innerX + px(2.0F);
		float iconY = innerTop + (brandH - iconSize) * 0.5F;
		UiPainter.rect(dl, iconX, iconY, iconSize, iconSize, px(10.0F), UiPainter.withAlpha(pal.accent, pal.light ? 0.13F : 0.18F));
		UiPainter.rectOutline(dl, iconX + px(0.6F), iconY + px(0.6F), iconSize - px(1.2F), iconSize - px(1.2F), px(9.5F), UiPainter.withAlpha(pal.accent, 0.38F), px(1.1F));
		Icons.draw(dl, Icons.BRAND, iconX + iconSize * 0.5F, iconY + iconSize * 0.5F, px(19.0F), pal.accent, px(1.8F));

		float textX = iconX + iconSize + px(10.0F);
		float namePx = font(15.4F);
		float subPx = font(9.4F);
		float brandStackH = px(1.0F) + UiPainter.lineHeight(FontWeight.BOLD, namePx) + px(1.0F) + UiPainter.lineHeight(FontWeight.MEDIUM, subPx);

		if (fs > 1.0F && brandStackH > brandH) {
			// A large Font Scale must not push the name and version out of the compact brand block.
			float fit = (brandH - px(2.0F)) / Math.max(px(1.0F), brandStackH - px(2.0F));
			namePx *= fit;
			subPx *= fit;
		}

		UiPainter.text(dl, FontWeight.BOLD, namePx, textX, iconY + px(1.0F), pal.text, "Core Lib");
		UiPainter.text(dl, FontWeight.MEDIUM, subPx, textX, iconY + px(1.0F) + UiPainter.lineHeight(FontWeight.BOLD, namePx) + px(1.0F), pal.textFaint, ChangelogManager.installedLabel());

		// Hairline under the brand.
		float divY = innerTop + brandH + px(7.0F);
		UiPainter.rect(dl, innerX, divY, innerW, px(1.0F), 0.0F, pal.divider);

		// Footer: the temporary Discord button.
		float footerBtnH = px(30.0F);
		float footerY = innerBottom - footerBtnH;
		float footerDivY = footerY - px(7.0F);

		float navTop = divY + px(7.0F);
		float navBottom = footerDivY - px(7.0F);
		float navH = Math.max(0.0F, navBottom - navTop);

		// Rows: All Mods and every module in the first group, the Core Lib pages in the second.
		List<Module> modules = CoreLib.modules().all();
		int genRows = GENERAL_ROWS.size();
		float itemH = px(23.0F);
		float itemGap = px(2.0F);
		float labelH = px(18.0F);
		float modRowsTop = labelH;
		float genLabelTop = modRowsTop + (modules.size() + 1) * (itemH + itemGap) + px(5.0F);
		float genRowsTop = genLabelTop + labelH;
		float naturalH = genRowsTop + genRows * (itemH + itemGap) - itemGap;
		float maxScroll = Math.max(0.0F, naturalH - navH);

		// Wheel over the sidebar scrolls the row list when the window is too short for it.
		float wheel = ImGui.getIO().getMouseWheel();

		if (windowHovered && wheel != 0.0F && mouseIn(x, navTop, w, navH)) {
			sideScrollTarget -= wheel * px(56.0F);
		}

		sideScrollTarget = Math.max(0.0F, Math.min(maxScroll, sideScrollTarget));

		// After a page change or a height change, move the selected row into view.
		String pageKey = tab.name() + "|" + (selectedModule == null ? "" : selectedModule);

		if (!sideRevealKey.equals(pageKey) || Math.abs(navH - sideRevealHeight) > 0.5F) {
			sideRevealKey = pageKey;
			sideRevealHeight = navH;
			float selTop = -1.0F;

			if (tab == Tab.MODULES) {
				if (selectedModule == null) {
					selTop = modRowsTop;
				} else {
					for (int i = 0; i < modules.size(); i++) {
						if (modules.get(i).id().equals(selectedModule)) {
							selTop = modRowsTop + (i + 1) * (itemH + itemGap);
							break;
						}
					}
				}
			} else {
				int gi = generalIndex(tab);

				if (gi >= 0) {
					selTop = genRowsTop + gi * (itemH + itemGap);
				}
			}

			if (selTop >= 0.0F && maxScroll > 0.0F) {
				if (selTop < sideScrollTarget) {
					sideScrollTarget = selTop - px(4.0F);
				} else if (selTop + itemH > sideScrollTarget + navH) {
					sideScrollTarget = selTop + itemH - navH + px(4.0F);
				}

				sideScrollTarget = Math.max(0.0F, Math.min(maxScroll, sideScrollTarget));
			}
		}

		float smoothing = 1.0F - (float) Math.exp(-frameDt * 16.0F * Math.max(0.25F, theme.animationSpeed()));
		sideScroll += (sideScrollTarget - sideScroll) * smoothing;

		if (Math.abs(sideScrollTarget - sideScroll) < 0.05F) {
			sideScroll = sideScrollTarget;
		}

		sideScroll = Math.max(0.0F, Math.min(maxScroll, sideScroll));

		boolean navGo = false;
		Tab navTab = null;
		String navModuleId = null;

		float labelPx = font(9.4F);
		float labelLineH = UiPainter.lineHeight(FontWeight.BOLD, labelPx);
		float rowFontPx = font(11.9F);
		float rowLineH = UiPainter.lineHeight(FontWeight.MEDIUM, rowFontPx);
		float countPx = font(10.0F);
		float countLineH = UiPainter.lineHeight(FontWeight.REGULAR, countPx);

		if (fs > 1.0F) {
			// A large Font Scale must not overflow the compact rows and group labels.
			if (labelLineH > labelH * 0.72F) {
				labelPx *= labelH * 0.72F / labelLineH;
				labelLineH = UiPainter.lineHeight(FontWeight.BOLD, labelPx);
			}

			if (rowLineH > itemH * 0.68F) {
				rowFontPx *= itemH * 0.68F / rowLineH;
				rowLineH = UiPainter.lineHeight(FontWeight.MEDIUM, rowFontPx);
			}

			if (countLineH > itemH * 0.60F) {
				countPx *= itemH * 0.60F / countLineH;
				countLineH = UiPainter.lineHeight(FontWeight.REGULAR, countPx);
			}
		}

		boolean insideNav = mouseY >= navTop && mouseY <= navBottom;

		dl.pushClipRect(innerX - px(2.0F), navTop, innerX + innerW + px(2.0F), navBottom, true);

		float labelY = navTop - sideScroll + (labelH - labelLineH) * 0.5F;

		if (labelY + labelLineH > navTop && labelY < navBottom) {
			UiPainter.text(dl, FontWeight.BOLD, labelPx, innerX + px(10.0F), labelY, pal.textFaint, "MODULES");
		}

		// All Mods row with the module count.
		float allY = navTop + modRowsTop - sideScroll;

		if (allY + itemH > navTop && allY < navBottom) {
			boolean selected = tab == Tab.MODULES && selectedModule == null;
			boolean clicked = insideNav && hit("side#all", innerX, allY, innerW, itemH);
			boolean hovered = insideNav && ImGui.isItemHovered();
			drawSideRow(innerX, allY, innerW, itemH, rowFontPx, rowLineH, selected, hovered, Icons.GRID, false, 0, 0, "All Mods", String.valueOf(modules.size()), countPx, countLineH);

			if (clicked) {
				navGo = true;
				navTab = Tab.MODULES;
				navModuleId = null;
			}
		}

		// One row per module, with a status dot and the number of settings.
		for (int i = 0; i < modules.size(); i++) {
			Module module = modules.get(i);
			ModuleDescriptor d = module.descriptor();
			float rowY = navTop + modRowsTop - sideScroll + (i + 1) * (itemH + itemGap);

			if (rowY + itemH <= navTop || rowY >= navBottom) {
				continue;
			}

			boolean selected = tab == Tab.MODULES && d.id().equals(selectedModule);
			boolean enabled = CoreLib.modules().status(d.id()).enabled();
			boolean clicked = insideNav && hit("side#mod#" + d.id(), innerX, rowY, innerW, itemH);
			boolean hovered = insideNav && ImGui.isItemHovered();
			int settingCount = settingCount(d.id());
			drawSideRow(innerX, rowY, innerW, itemH, rowFontPx, rowLineH, selected, hovered, 0, true,
				enabled ? pal.accent : UiPainter.withAlpha(pal.textFaint, 0.70F),
				enabled ? UiPainter.withAlpha(pal.accent, 0.20F) : 0,
				d.name(), settingCount > 0 ? String.valueOf(settingCount) : "", countPx, countLineH);

			if (clicked) {
				navGo = true;
				navTab = Tab.MODULES;
				navModuleId = d.id();
			}
		}

		// GENERAL label and the Core Lib pages.
		float genLabelY = navTop + genLabelTop - sideScroll + (labelH - labelLineH) * 0.5F;

		if (genLabelY + labelLineH > navTop && genLabelY < navBottom) {
			UiPainter.text(dl, FontWeight.BOLD, labelPx, innerX + px(10.0F), genLabelY, pal.textFaint, "GENERAL");
		}

		for (int i = 0; i < genRows; i++) {
			GeneralRow generalRow = GENERAL_ROWS.get(i);
			String label = generalRow.label();
			int icon = generalRow.icon();
			Tab target = generalRow.tab();
			float rowY = navTop + genRowsTop - sideScroll + i * (itemH + itemGap);

			if (rowY + itemH <= navTop || rowY >= navBottom) {
				continue;
			}

			boolean selected = tab == target;
			boolean clicked = insideNav && hit("side#tab#" + target.name(), innerX, rowY, innerW, itemH);
			boolean hovered = insideNav && ImGui.isItemHovered();
			drawSideRow(innerX, rowY, innerW, itemH, rowFontPx, rowLineH, selected, hovered, icon, false, 0, 0, label, "", countPx, countLineH);

			if (clicked) {
				navGo = true;
				navTab = target;
				navModuleId = null;
			}
		}

		dl.popClipRect();

		// Thin scrollbar inside the sidebar when the row list scrolls.
		if (maxScroll > 0.0F) {
			float sbW = px(3.5F);
			float sbX = x + w - px(8.0F);
			float thumbH = Math.max(px(28.0F), navH * navH / naturalH);
			float thumbY = navTop + (navH - thumbH) * (sideScroll / maxScroll);
			boolean overSide = mouseIn(x, navTop, w, navH) && windowHovered;
			UiPainter.rect(dl, sbX, thumbY, sbW, thumbH, sbW * 0.5F, overSide ? pal.scrollbarHover : pal.scrollbar);
		}

		// Footer: divider and the temporary Discord button.
		UiPainter.rect(dl, innerX, footerDivY, innerW, px(1.0F), 0.0F, pal.divider);

		if (discordButton(innerX, footerY, innerW, footerBtnH)) {
			openDiscord();
		}

		if (brandClicked) {
			navGo = true;
			navTab = Tab.MODULES;
			navModuleId = null;
		}

		if (navGo) {
			go(navTab == null ? Tab.MODULES : navTab, navModuleId);
		}
	}

	private void drawSideRow(float x, float y, float w, float h, float rowFontPx, float rowLineH, boolean selected, boolean hovered,
		int iconId, boolean dot, int dotFill, int dotRing, String label, String count, float countFontPx, float countLineH) {
		float rowR = Math.min(px(9.0F), h * 0.5F);

		if (selected) {
			UiPainter.rect(dl, x, y, w, h, rowR, pal.navSelected);
			UiPainter.rectOutline(dl, x + px(0.5F), y + px(0.5F), w - px(1.0F), h - px(1.0F), Math.max(0.0F, rowR - px(0.5F)), pal.navSelectedBorder, px(1.0F));
		} else if (hovered) {
			UiPainter.rect(dl, x, y, w, h, rowR, pal.navHover);
		}

		float cy = y + h * 0.5F;
		float slotCx = x + px(20.0F);
		int fg = selected || hovered ? pal.text : pal.textDim;

		if (dot) {
			if (dotRing != 0) {
				UiPainter.circle(dl, slotCx, cy, px(5.4F), dotRing, 0, 0);
			}

			UiPainter.circle(dl, slotCx, cy, px(3.0F), dotFill, 0, 0);
		} else if (iconId > 0) {
			Icons.draw(dl, iconId, slotCx, cy, px(14.0F), selected ? pal.accent : (hovered ? pal.text : pal.textDim), px(1.7F));
		}

		String countText = count == null ? "" : count;
		float countW = countText.isEmpty() ? 0.0F : UiPainter.textWidth(FontWeight.REGULAR, countFontPx, countText);
		float labelX = x + px(35.0F);
		float labelMax = Math.max(px(20.0F), w - px(35.0F) - px(10.0F) - (countW > 0.0F ? countW + px(8.0F) : 0.0F));
		UiPainter.text(dl, FontWeight.MEDIUM, rowFontPx, labelX, cy - rowLineH * 0.5F, fg, UiPainter.trim(FontWeight.MEDIUM, rowFontPx, label, labelMax));

		if (countW > 0.0F) {
			UiPainter.textRight(dl, FontWeight.REGULAR, countFontPx, x + w - px(11.0F), cy - countLineH * 0.5F, selected ? pal.textDim : pal.textFaint, countText);
		}
	}

	private static int generalIndex(Tab page) {
		for (int i = 0; i < GENERAL_ROWS.size(); i++) {
			if (GENERAL_ROWS.get(i).tab() == page) {
				return i;
			}
		}

		return -1;
	}

	private int settingCount(String moduleId) {
		Config config = CoreLib.modules().config(moduleId);

		if (config == null) {
			return 0;
		}

		int count = 0;

		for (Setting<?> setting : config.settings()) {
			if (setting.isVisible()) {
				count++;
			}
		}

		return count;
	}

	/** Temporary blue Discord button in the sidebar footer. */
	private boolean discordButton(float x, float y, float w, float h) {
		boolean clicked = hit("side#discord", x, y, w, h);
		boolean hovered = ImGui.isItemHovered();
		float r = h * 0.5F;
		UiPainter.rect(dl, x, y, w, h, r, hovered ? UiPainter.lighten(DISCORD_BLUE, 0.12F) : DISCORD_BLUE);
		UiPainter.rect(dl, x + r * 0.6F, y + px(1.0F), w - r * 1.2F, px(1.0F), px(0.5F), UiPainter.withAlpha(0xFFFFFFFF, 0.22F));
		UiPainter.rectOutline(dl, x + px(0.5F), y + px(0.5F), w - px(1.0F), h - px(1.0F), Math.max(0.0F, r - px(0.5F)), UiPainter.withAlpha(0xFFFFFFFF, hovered ? 0.36F : 0.20F), px(1.0F));
		float textPx = font(12.3F);
		UiPainter.textCentered(dl, FontWeight.BOLD, textPx, x + w * 0.5F, y + (h - UiPainter.lineHeight(FontWeight.BOLD, textPx)) * 0.5F, 0xFFFFFFFF, "Discord");
		return clicked;
	}

	/** Opens the temporary Discord link; if the browser cannot start, copies the link instead. */
	private void openDiscord() {
		try {
			Util.getPlatform().openUri(DISCORD_URL);
		} catch (Throwable throwable) {
			GLFW.glfwSetClipboardString(minecraft.getWindow().handle(), DISCORD_URL);
			CoreLib.notify(NotificationType.INFO, "Discord link copied", "Paste the link in your browser to open Discord.");
		}
	}

	private boolean navRoundButton(String id, float x, float y, float size, int iconId) {
		boolean clicked = hit(id, x, y, size, size);
		boolean hovered = ImGui.isItemHovered();
		float r = size * 0.5F;
		UiPainter.rect(dl, x, y, size, size, r, hovered ? pal.pillHover : pal.pillFill);
		UiPainter.rectOutline(dl, x + px(0.5F), y + px(0.5F), size - px(1.0F), size - px(1.0F), Math.max(0.0F, r - px(0.5F)), pal.pillBorder, px(1.0F));
		Icons.draw(dl, iconId, x + size * 0.5F, y + size * 0.5F, px(13.0F), hovered ? pal.accent : pal.textDim, px(1.8F));
		return clicked;
	}

	/** Draws the page masthead and returns the top of the page content. */
	private float renderHeader(float mainX, float mainY, float mainW) {
		boolean modulePage = false;
		Module module = null;
		ModuleDescriptor descriptor = null;

		if (tab == Tab.MODULES && selectedModule != null) {
			module = CoreLib.modules().find(selectedModule).orElse(null);

			if (module != null) {
				modulePage = true;
				descriptor = module.descriptor();
			}
		}

		boolean showSearch = modulePage || tab == Tab.MODULES || tab == Tab.SOCIAL || tab == Tab.KEYS || (tab == Tab.CHANGELOG && !ChangelogManager.snapshot().links().isEmpty());
		boolean resetEnabled = modulePage || tab == Tab.APPEARANCE;
		float searchW = Math.min(px(236.0F), mainW * 0.28F);
		float ctrlH = px(36.0F);
		float resetW = px(88.0F);
		float searchX = mainX + mainW - searchW;
		float resetX = (showSearch ? searchX - px(10.0F) : mainX + mainW) - resetW;

		if (modulePage) {
			// Row 1: back pill, round previous / next buttons and the module counter.
			float backH = px(30.0F);
			float backW = px(96.0F);
			float backY = mainY;
			boolean backClicked = hit("hdr#back", mainX, backY, backW, backH);
			boolean backHovered = ImGui.isItemHovered();
			float br = backH * 0.5F;
			UiPainter.rect(dl, mainX, backY, backW, backH, br, backHovered ? pal.pillHover : pal.pillFill);
			UiPainter.rectOutline(dl, mainX + px(0.5F), backY + px(0.5F), backW - px(1.0F), backH - px(1.0F), Math.max(0.0F, br - px(0.5F)), pal.pillBorder, px(1.0F));
			Icons.draw(dl, Icons.CHEVRON_LEFT, mainX + px(15.0F), backY + backH * 0.5F, px(13.0F), backHovered ? pal.text : pal.textDim, px(1.8F));
			UiPainter.text(dl, FontWeight.MEDIUM, font(11.4F), mainX + px(26.0F), backY + (backH - UiPainter.lineHeight(FontWeight.MEDIUM, font(11.4F))) * 0.5F, backHovered ? pal.text : pal.textDim, "All Mods");

			boolean navGo = false;
			String navModuleId = null;

			if (backClicked) {
				navGo = true;
			}

			List<Module> all = CoreLib.modules().all();
			int idx = moduleIndex(descriptor.id());
			float navX = mainX + backW + px(10.0F);
			float navSize = px(30.0F);

			if (all.size() > 1) {
				Module prev = all.get((idx - 1 + all.size()) % all.size());
				Module next = all.get((idx + 1) % all.size());

				if (navRoundButton("hdr#prev", navX, backY, navSize, Icons.CHEVRON_LEFT)) {
					navGo = true;
					navModuleId = prev.id();
				}

				if (navRoundButton("hdr#next", navX + navSize + px(6.0F), backY, navSize, Icons.CHEVRON_RIGHT)) {
					navModuleId = next.id();
				}

				String pos = String.format(Locale.ROOT, "Module %02d of %02d", idx + 1, all.size());
				float posPx = font(11.0F);
				UiPainter.text(dl, FontWeight.MEDIUM, posPx, navX + navSize * 2.0F + px(14.0F), backY + (backH - UiPainter.lineHeight(FontWeight.MEDIUM, posPx)) * 0.5F, pal.textFaint, pos);
			}

			// Row 2: icon tile and title on the left, Reset and Search on the right.
			float rowY = mainY + px(44.0F);
			float iconSize = px(44.0F);
			UiPainter.rect(dl, mainX, rowY, iconSize, iconSize, px(13.0F), UiPainter.withAlpha(pal.accent, pal.light ? 0.13F : 0.18F));
			UiPainter.rectOutline(dl, mainX + px(0.6F), rowY + px(0.6F), iconSize - px(1.2F), iconSize - px(1.2F), px(12.4F), UiPainter.withAlpha(pal.accent, 0.32F), px(1.1F));
			Icons.draw(dl, Icons.BOX, mainX + iconSize * 0.5F, rowY + iconSize * 0.5F, px(23.0F), pal.accent, px(1.8F));

			float textX = mainX + iconSize + px(13.0F);
			float titlePx = font(23.5F);
			float titleLineH = UiPainter.lineHeight(FontWeight.BOLD, titlePx);
			float titleY = rowY + px(0.5F);
			float ctrlY = rowY + px(3.0F);
			float ctrlLimitX = (resetEnabled ? resetX : searchX) - px(16.0F);
			String titleShown = UiPainter.trim(FontWeight.BOLD, titlePx, descriptor.name(), Math.max(px(80.0F), ctrlLimitX - textX));
			UiPainter.text(dl, FontWeight.BOLD, titlePx, textX, titleY, pal.text, titleShown);
			float titleW = UiPainter.textWidth(FontWeight.BOLD, titlePx, titleShown);
			float metaMax = Math.max(px(80.0F), ctrlLimitX - (textX + titleW + px(12.0F)));

			if (metaMax > px(60.0F)) {
				StringBuilder meta = new StringBuilder();

				if (!descriptor.author().isBlank()) {
					meta.append("by ").append(descriptor.author()).append("  ·  ");
				}

				meta.append('v').append(descriptor.version());
				float metaPx = font(11.2F);
				UiPainter.text(dl, FontWeight.REGULAR, metaPx, textX + titleW + px(12.0F), titleY + (titleLineH - UiPainter.lineHeight(FontWeight.REGULAR, metaPx)) * 0.5F + px(1.0F), pal.textFaint, UiPainter.trim(FontWeight.REGULAR, metaPx, meta.toString(), metaMax));
			}

			float subPx = font(12.0F);
			String desc = descriptor.description();

			if (desc != null && !desc.isBlank()) {
				UiPainter.text(dl, FontWeight.REGULAR, subPx, textX, rowY + px(35.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, subPx, desc, Math.max(px(80.0F), ctrlLimitX - textX)));
			}

			if (resetEnabled && btn("hdr#reset", resetX, ctrlY, resetW, ctrlH, "Reset", Icons.RESET, BTN_GHOST, true)) {
				handleReset(module);
			}

			if (showSearch) {
				drawSearchField(searchX, ctrlY, searchW, ctrlH);
			}

			if (navGo || navModuleId != null) {
				go(Tab.MODULES, navModuleId);
				return navModuleId == null ? mainY + px(80.0F) : mainY + px(106.0F);
			}

			return mainY + px(106.0F);
		}

		String title = switch (tab) {
			case MODULES -> "All Mods";
			case KEYS -> "Keybinds";
			case SOCIAL -> "Social";
			case PROFILES -> "Profiles";
			case APPEARANCE -> "Appearance";
			case SETTINGS -> "Settings";
			case CHANGELOG -> "Changelog";
			case HUD -> "HUD";
		};
		String subtitle = switch (tab) {
			case MODULES -> CoreLib.modules().count() + " modules  ·  " + enabledCount() + " enabled";
			case KEYS -> "Click a bind to change it  ·  Esc cancels  ·  Backspace clears";
			case SOCIAL -> "Teams shared by your mods, players and relation lists";
			case PROFILES -> "Save and load module states and settings";
			case APPEARANCE -> "Theme, glass and layout";
			case SETTINGS -> "GUI keybind and notification settings";
			case CHANGELOG -> "Updates from linked Modrinth pages";
			case HUD -> "Every widget with its anchor, scale and visibility  ·  Open the editor to drag widgets";
		};

		float titlePx = font(25.5F);
		UiPainter.text(dl, FontWeight.BOLD, titlePx, mainX, mainY + px(2.0F), pal.text, title);
		float subPx = font(12.2F);
		float controlsW = (showSearch ? searchW + px(10.0F) : 0.0F) + (resetEnabled ? resetW + px(10.0F) : 0.0F);
		float subMax = mainW - controlsW - px(16.0F);

		if (!subtitle.isBlank()) {
			UiPainter.text(dl, FontWeight.REGULAR, subPx, mainX, mainY + px(40.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, subPx, subtitle, Math.max(px(80.0F), subMax)));
		}

		float ctrlY = mainY + px(8.0F);

		if (resetEnabled && btn("hdr#reset", resetX, ctrlY, resetW, ctrlH, "Reset", Icons.RESET, BTN_GHOST, true)) {
			handleReset(null);
		}

		if (showSearch) {
			drawSearchField(searchX, ctrlY, searchW, ctrlH);
		}

		return mainY + px(80.0F);
	}

	private void handleReset(@Nullable Module module) {
		closeColorEditor();

		if (module != null) {
			Config config = CoreLib.modules().config(module.id());

			if (config != null) {
				config.resetAll();
				CoreLib.notify(NotificationType.INFO, module.descriptor().name() + " reset", "Every setting of this module is back to its default.");
			}

			return;
		}

		if (tab == Tab.APPEARANCE) {
			CoreLib.themes().applyPreset("midnight");
			CoreLib.themes().setGlassStyle(GlassStyle.DARK);
			CoreLib.themes().setCornerRadius(18.0F);
			CoreLib.themes().setUiScale(1.0F);
			CoreLib.themes().setFontScale(1.0F);
			CoreLib.themes().setAnimationSpeed(1.0F);
			CoreLib.notify(NotificationType.INFO, "Appearance reset", "Midnight glass theme and default appearance settings restored.");
		}
	}

	private void drawSearchField(float x, float y, float w, float h) {
		textInput("##corelib_search", x, y, w, h, search, "Search", font(12.3F), true, px(34.0F));
		Icons.draw(dl, Icons.SEARCH, x + px(17.0F), y + h * 0.5F, px(14.0F), pal.textDim, px(1.7F));
	}

	private int enabledCount() {
		int count = 0;

		for (Module module : CoreLib.modules().all()) {
			if (CoreLib.modules().status(module.id()).enabled()) {
				count++;
			}
		}

		return count;
	}

	// ------------------------------------------------------------------
	// Shared widgets
	// ------------------------------------------------------------------

	private float px(float base) {
		return base * s;
	}

	private float font(float base) {
		return base * s * fs;
	}

	private boolean mouseIn(float x, float y, float w, float h) {
		return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
	}

	/** Early input gate: no key capture, opening motion finished, sliding page content ready. */
	private boolean acceptsInput() {
		return capturingBind == null && openReady && (!contentPhase || contentReady);
	}

	/** Registers an invisible ImGui button and returns true when it was clicked. */
	private boolean hit(String id, float x, float y, float w, float h) {
		return itemHit(id, x, y, w, h, 0);
	}

	/** Registers an invisible item and returns true when it was clicked with one of the given mouse buttons. */
	private boolean itemHit(String id, float x, float y, float w, float h, int flags) {
		// Nothing takes a click while the opening motion runs. After a page switch the
		// sidebar and header stay live; only the page content that slides in waits.
		if (!acceptsInput()) {
			return false;
		}

		// While an in-window popup is open the page under it ignores clicks,
		// and the popup layer gets every click. AllowOverlap keeps a blocked
		// item from holding the hovered id that the popup items need.
		boolean blocked = !inPopupLayer && (activePopup != null || suppressHits);

		if (blocked) {
			ImGui.beginDisabled(true);
			ImGui.setNextItemAllowOverlap();
		}

		ImGui.setCursorScreenPos(x, y);
		boolean clicked = ImGui.invisibleButton(id, Math.max(1.0F, w), Math.max(1.0F, h), flags);

		if (blocked) {
			ImGui.endDisabled();
			return false;
		}

		return clicked;
	}

	/** True when the last registered item was right-clicked and its page may take input. */
	private boolean itemRightClicked() {
		return acceptsInput() && !inPopupLayer && activePopup == null && !suppressHits && ImGui.isItemClicked(1);
	}

	/** Registers an invisible item that only reacts to right-click. Returns true on right-click. */
	private boolean rightHit(String id, float x, float y, float w, float h) {
		return itemHit(id, x, y, w, h, ImGuiButtonFlags.MouseButtonRight);
	}

	private boolean btn(String id, float x, float y, float w, float h, String label, int iconId, int kind, boolean enabled) {
		return btnSel(id, x, y, w, h, label, iconId, kind, enabled, false);
	}

	private boolean btnSel(String id, float x, float y, float w, float h, String label, int iconId, int kind, boolean enabled, boolean selected) {
		boolean clicked = hit(id, x, y, w, h);
		boolean hovered = enabled && ImGui.isItemHovered();
		float radius = Math.min(h * 0.5F, px(11.0F));
		int bg;
		int border = 0;
		int fg;

		if (!enabled) {
			bg = kind == BTN_PRIMARY ? UiPainter.alpha(pal.accent, 0.35F) : UiPainter.alpha(pal.pillFill, 0.55F);
			border = UiPainter.alpha(pal.pillBorder, 0.4F);
			fg = UiPainter.alpha(kind == BTN_PRIMARY ? pal.onAccent : pal.pillText, 0.45F);
		} else if (selected || kind == BTN_PRIMARY) {
			bg = hovered ? UiPainter.lighten(pal.accent, 0.10F) : pal.accent;
			fg = pal.onAccent;
		} else if (kind == BTN_SOFT) {
			bg = UiPainter.withAlpha(pal.accent, hovered ? 0.30F : 0.20F);
			border = UiPainter.withAlpha(pal.accent, hovered ? 0.55F : 0.42F);
			fg = pal.light ? UiPainter.darken(pal.accent, 0.10F) : pal.accent;
		} else if (kind == BTN_SUBTLE) {
			bg = hovered ? pal.navHover : 0;
			fg = hovered ? pal.text : pal.textDim;
		} else if (kind == BTN_DANGER) {
			bg = UiPainter.withAlpha(pal.error, hovered ? 0.24F : 0.12F);
			border = UiPainter.withAlpha(pal.error, 0.32F);
			fg = pal.error;
		} else {
			bg = hovered ? pal.pillHover : pal.pillFill;
			border = hovered ? UiPainter.lighten(pal.pillBorder, 0.15F) : pal.pillBorder;
			fg = pal.pillText;
		}

		if (bg != 0) {
			UiPainter.rect(dl, x, y, w, h, radius, bg);
		}

		if (border != 0) {
			UiPainter.rectOutline(dl, x + px(0.6F), y + px(0.6F), w - px(1.2F), h - px(1.2F), radius, border, px(1.1F));
		}

		float fontPx = font(12.3F);
		float textW = label == null || label.isEmpty() ? 0.0F : UiPainter.textWidth(FontWeight.MEDIUM, fontPx, label);
		float iconPx = iconId > 0 ? h * 0.50F : 0.0F;
		float gap = iconId > 0 && textW > 0.0F ? px(6.0F) : 0.0F;
		float total = iconPx + gap + textW;
		float startX = x + (w - total) * 0.5F;

		if (iconId > 0) {
			Icons.draw(dl, iconId, startX + iconPx * 0.5F, y + h * 0.5F, iconPx, fg, px(1.7F));
		}

		if (textW > 0.0F) {
			UiPainter.text(dl, FontWeight.MEDIUM, fontPx, startX + iconPx + gap, y + (h - UiPainter.lineHeight(FontWeight.MEDIUM, fontPx)) * 0.5F, fg, label);
		}

		return clicked && enabled;
	}

	private boolean iconBtn(String id, float x, float y, float size, int iconId, int color, float iconPx, float stroke) {
		boolean clicked = hit(id, x, y, size, size);
		boolean hovered = ImGui.isItemHovered();

		if (hovered) {
			UiPainter.rect(dl, x, y, size, size, px(8.0F), pal.navHover);
		}

		Icons.draw(dl, iconId, x + size * 0.5F, y + size * 0.5F, iconPx, hovered ? pal.accent : color, stroke);
		return clicked;
	}

	/** Pill switch with a round knob. */
	private void drawSwitch(float x, float y, float w, float h, boolean on, boolean hovered, boolean enabled) {
		float radius = h * 0.5F;
		int track;

		if (!enabled) {
			track = UiPainter.alpha(on ? pal.accent : pal.toggleOff, 0.45F);
		} else if (on) {
			track = hovered ? UiPainter.lighten(pal.accent, 0.09F) : pal.accent;
		} else {
			track = hovered ? UiPainter.mix(pal.toggleOff, 0xFFFFFFFF, 0.12F) : pal.toggleOff;
		}

		UiPainter.rect(dl, x, y, w, h, radius, track);
		float inset = px(2.6F);
		float knob = h - inset * 2.0F;
		float kx = on ? x + w - inset - knob : x + inset;
		float ky = y + inset;
		UiPainter.circle(dl, kx + knob * 0.5F, ky + knob * 0.5F + px(0.7F), knob * 0.5F, UiPainter.rgba(0, 0, 0, 0.18F), 0, 0);
		UiPainter.circle(dl, kx + knob * 0.5F, ky + knob * 0.5F, knob * 0.5F, enabled ? 0xFFFFFFFF : UiPainter.rgba(255, 255, 255, 0.75F), 0, 0);
	}

	private boolean toggleControl(String id, float x, float y, float w, float h, boolean on, boolean enabled) {
		boolean clicked = hit(id, x, y, w, h);
		boolean hovered = enabled && ImGui.isItemHovered();
		drawSwitch(x, y, w, h, on, hovered, enabled);
		return clicked && enabled;
	}

	private float chip(float x, float y, String text, float fontPx, int fg, int bg, int border, float padX, float h) {
		float tw = UiPainter.textWidth(FontWeight.MEDIUM, fontPx, text);
		float w = tw + padX * 2.0F;
		float r = h * 0.5F;
		UiPainter.rect(dl, x, y, w, h, r, bg);

		if (border != 0) {
			UiPainter.rectOutline(dl, x + px(0.5F), y + px(0.5F), w - px(1.0F), h - px(1.0F), Math.max(0.0F, r - px(0.5F)), border, px(1.0F));
		}

		UiPainter.text(dl, FontWeight.MEDIUM, fontPx, x + padX, y + (h - UiPainter.lineHeight(FontWeight.MEDIUM, fontPx)) * 0.5F, fg, text);
		return w;
	}

	private boolean textInput(String id, float x, float y, float w, float h, ImString value, String hint, float fontPx, boolean enabled) {
		return textInput(id, x, y, w, h, value, hint, fontPx, enabled, px(12.0F));
	}

	private boolean textInput(String id, float x, float y, float w, float h, ImString value, String hint, float fontPx, boolean enabled, float padX) {
		if (!openReady) {
			enabled = false;
		}

		// ImGui draws any label text before "##" beside the field, so all IDs are hidden labels.
		String widgetId = id.startsWith("##") ? id : "##" + id;
		float baked = ImGuiLayer.bakedSize(fontPx);
		float padY = Math.max(0.0F, (h - baked) * 0.5F - px(1.0F));
		ImGui.pushStyleVar(ImGuiStyleVar.FramePadding, padX, padY);
		ImGui.pushStyleVar(ImGuiStyleVar.FrameRounding, h * 0.5F);
		ImGui.pushStyleVar(ImGuiStyleVar.FrameBorderSize, 1.0F);
		ImGui.pushStyleColor(ImGuiCol.FrameBg, UiPainter.imgui(pal.inputFill));
		ImGui.pushStyleColor(ImGuiCol.FrameBgHovered, UiPainter.imgui(pal.inputHover));
		ImGui.pushStyleColor(ImGuiCol.FrameBgActive, UiPainter.imgui(pal.inputFill));
		ImGui.pushStyleColor(ImGuiCol.Border, UiPainter.imgui(pal.inputBorder));
		ImGui.pushStyleColor(ImGuiCol.Text, UiPainter.imgui(pal.text));
		ImGui.pushStyleColor(ImGuiCol.TextDisabled, UiPainter.imgui(pal.textFaint));
		ImGui.pushStyleColor(ImGuiCol.TextSelectedBg, UiPainter.imgui(UiPainter.withAlpha(pal.accent, 0.30F)));
		ImGui.pushStyleColor(ImGuiCol.CheckMark, UiPainter.imgui(pal.accent));
		ImGuiLayer.pushFont(FontWeight.REGULAR, fontPx);
		boolean blocked = !inPopupLayer && (activePopup != null || suppressHits || (contentPhase && !contentReady));

		if (!enabled || blocked) {
			ImGui.beginDisabled(true);
		}

		if (blocked) {
			ImGui.setNextItemAllowOverlap();
		}

		ImGui.setCursorScreenPos(x, y);
		ImGui.setNextItemWidth(w);
		boolean changed = ImGui.inputTextWithHint(widgetId, hint, value);

		if (!enabled || blocked) {
			ImGui.endDisabled();
		}

		ImGuiLayer.popFont();
		ImGui.popStyleColor(8);
		ImGui.popStyleVar(3);
		return changed && enabled && !blocked;
	}

	private boolean matches(String... parts) {
		String query = search.get().trim().toLowerCase(Locale.ROOT);

		if (query.isEmpty()) {
			return true;
		}

		for (String part : parts) {
			if (part != null && part.toLowerCase(Locale.ROOT).contains(query)) {
				return true;
			}
		}

		return false;
	}

	private void setMaxScroll(float contentBottom, float pageTop) {
		lastMaxScroll = Math.max(0.0F, contentBottom - pageTop - contentH);
	}

	private static String pretty(String name) {
		if (name == null || name.isBlank()) {
			return "";
		}

		String[] words = name.toLowerCase(Locale.ROOT).split("_");
		StringBuilder builder = new StringBuilder();

		for (String word : words) {
			if (word.isEmpty()) {
				continue;
			}

			if (!builder.isEmpty()) {
				builder.append(' ');
			}

			builder.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
		}

		return builder.toString();
	}

	@SuppressWarnings("unchecked")
	private boolean rawSet(Setting<?> setting, Object value) {
		return ((Setting<Object>) setting).setValue(value);
	}

	// ------------------------------------------------------------------
	// Pages (implemented in the next section of this file)
	// ------------------------------------------------------------------

	private void renderHomePage(float top) {
		// A small top gap keeps the filter pills clear of the content clip edge.
		float y = top + px(8.0F);

		List<Module> all = CoreLib.modules().all();
		List<Module> visible = new ArrayList<>();

		for (Module module : all) {
			ModuleDescriptor d = module.descriptor();
			boolean on = CoreLib.modules().status(d.id()).enabled();

			if (homeFilter == 1 && !on) {
				continue;
			}

			if (homeFilter == 2 && on) {
				continue;
			}

			if (matches(d.name(), d.description(), d.id(), d.author())) {
				visible.add(module);
			}
		}

		// Filter pills and a count line above the card grid.
		String[] filterLabels = {"All", "Enabled", "Disabled"};
		float fx = contentX;
		float filterPx = font(11.2F);
		float filterH = Math.max(px(28.0F), UiPainter.lineHeight(FontWeight.MEDIUM, filterPx) + px(10.0F));

		for (int i = 0; i < 3; i++) {
			float fw = UiPainter.textWidth(FontWeight.MEDIUM, filterPx, filterLabels[i]) + px(26.0F);
			boolean selected = homeFilter == i;
			boolean fclicked = hit("home#filter#" + i, fx, y, fw, filterH);
			boolean fhover = ImGui.isItemHovered();
			float fr = filterH * 0.5F;

			if (selected) {
				UiPainter.rect(dl, fx, y, fw, filterH, fr, pal.accent);
			} else {
				UiPainter.rect(dl, fx, y, fw, filterH, fr, fhover ? pal.pillHover : pal.pillFill);
				UiPainter.rectOutline(dl, fx + px(0.5F), y + px(0.5F), fw - px(1.0F), filterH - px(1.0F), Math.max(0.0F, fr - px(0.5F)), pal.pillBorder, px(1.0F));
			}

			UiPainter.text(dl, FontWeight.MEDIUM, filterPx, fx + px(13.0F), y + (filterH - UiPainter.lineHeight(FontWeight.MEDIUM, filterPx)) * 0.5F, selected ? pal.onAccent : (fhover ? pal.text : pal.textDim), filterLabels[i]);

			if (fclicked) {
				homeFilter = i;
			}

			fx += fw + px(6.0F);
		}

		String countLabel = visible.size() + (visible.size() == 1 ? " module" : " modules");
		float countPx = font(10.8F);
		UiPainter.textRight(dl, FontWeight.REGULAR, countPx, contentX + contentW, y + (filterH - UiPainter.lineHeight(FontWeight.REGULAR, countPx)) * 0.5F, pal.textFaint, countLabel);
		y += filterH + px(14.0F);

		if (visible.isEmpty()) {
			float emptyY = y + px(56.0F);
			float cx = contentX + contentW * 0.5F;
			UiPainter.circle(dl, cx, emptyY, px(28.0F), pal.navHover, pal.cardBorder, px(1.2F));
			Icons.draw(dl, Icons.SEARCH, cx, emptyY, px(24.0F), pal.textDim, px(1.8F));
			UiPainter.textCentered(dl, FontWeight.BOLD, font(15.0F), cx, emptyY + px(42.0F), pal.text, all.isEmpty() ? "No modules registered" : "No modules match");
			UiPainter.textCentered(dl, FontWeight.REGULAR, font(12.0F), cx, emptyY + px(64.0F), pal.textDim, all.isEmpty() ? "Install a mod that uses the Core Lib entrypoint." : "Try a different search or filter.");
			setMaxScroll(emptyY + px(100.0F), top);
			return;
		}

		int cols = contentW >= px(600.0F) ? 2 : 1;
		float gap = px(14.0F);
		float cardW = (contentW - gap * (cols - 1)) / cols;
		float cardH = px(128.0F);

		for (int i = 0; i < visible.size(); i++) {
			int col = i % cols;
			int row = i / cols;
			drawModuleCard(visible.get(i), contentX + col * (cardW + gap), y + row * (cardH + gap), cardW, cardH, i);
		}

		int rows = (visible.size() + cols - 1) / cols;
		float bottom = y + rows * cardH + (rows - 1) * gap;
		setMaxScroll(bottom, top);
	}

	private void drawModuleCard(Module module, float x, float y, float w, float h, int index) {
		// Staggered entry: each card fades and rises a little after the one before it.
		float delay = Math.min(index, 8) * 0.02F;
		float local = contentClock - delay;
		float cardEase = UiPainter.easeOut(UiPainter.clamp(local / 0.34F));
		float cardAlpha = UiPainter.smooth(UiPainter.clamp(local / 0.26F));
		y += (1.0F - cardEase) * px(16.0F);

		ModuleDescriptor d = module.descriptor();
		ModuleStatus status = CoreLib.modules().status(d.id());
		boolean hovered = mouseIn(x, y, w, h) && windowHovered;
		float r = cardR();

		float outerAlpha = UiPainter.masterAlpha();
		UiPainter.setMasterAlpha(outerAlpha * cardAlpha);

		// Rounded card with a soft top highlight and a tinted hover border.
		UiPainter.rect(dl, x, y, w, h, r, hovered ? pal.cardHover : pal.cardFill);
		UiPainter.rect(dl, x + r * 0.6F, y + px(1.0F), w - r * 1.2F, px(1.0F), px(0.5F), pal.outerHighlight);
		UiPainter.rectOutline(dl, x + px(0.6F), y + px(0.6F), w - px(1.2F), h - px(1.2F), Math.max(0.0F, r - px(0.6F)), hovered ? pal.cardHoverBorder : pal.cardBorder, px(1.3F));

		// Top row: rounded icon tile and name on the left, pill switch on the right.
		float badge = px(34.0F);
		float bx = x + px(16.0F);
		float by = y + px(14.0F);
		UiPainter.rect(dl, bx, by, badge, badge, px(10.0F), UiPainter.withAlpha(pal.accent, pal.light ? 0.13F : 0.18F));
		UiPainter.rectOutline(dl, bx + px(0.5F), by + px(0.5F), badge - px(1.0F), badge - px(1.0F), px(9.5F), UiPainter.withAlpha(pal.accent, 0.30F), px(1.0F));
		Icons.draw(dl, Icons.BOX, bx + badge * 0.5F, by + badge * 0.5F, px(18.0F), pal.accent, px(1.7F));

		float tw = px(40.0F);
		float th = px(22.0F);
		float tx = x + w - px(16.0F) - tw;
		float ty = y + px(17.0F);
		boolean overToggle = mouseIn(tx - px(6.0F), ty - px(6.0F), tw + px(12.0F), th + px(12.0F));
		boolean toggleHover = overToggle && windowHovered;

		float nameX = bx + badge + px(11.0F);
		float nameMax = tx - px(10.0F) - nameX;
		float namePx = font(14.4F);
		UiPainter.text(dl, FontWeight.BOLD, namePx, nameX, by + px(0.5F), pal.text, UiPainter.trim(FontWeight.BOLD, namePx, d.name(), nameMax));
		String meta = (d.author().isBlank() ? "" : "by " + d.author() + "  ·  ") + "v" + d.version();
		float metaPx = font(10.2F);
		UiPainter.text(dl, FontWeight.MEDIUM, metaPx, nameX, by + px(1.5F) + UiPainter.lineHeight(FontWeight.BOLD, namePx), pal.textFaint, UiPainter.trim(FontWeight.MEDIUM, metaPx, meta, nameMax));

		if (toggleHover) {
			UiPainter.rect(dl, tx - px(5.0F), ty - px(5.0F), tw + px(10.0F), th + px(10.0F), th * 0.5F + px(5.0F), pal.navHover);
		}

		drawSwitch(tx, ty, tw, th, status.enabled(), toggleHover, true);

		// Description, up to two lines.
		float descPx = font(11.7F);
		float descX = x + px(16.0F);
		List<String> lines = UiPainter.wrap(FontWeight.REGULAR, descPx, d.description(), w - px(32.0F));
		float descY = y + px(56.0F);
		float descStep = UiPainter.lineHeight(FontWeight.REGULAR, descPx) * 1.02F;

		for (int i = 0; i < Math.min(2, lines.size()); i++) {
			String line = lines.get(i);

			if (i == 1 && lines.size() > 2) {
				line = UiPainter.trim(FontWeight.REGULAR, descPx, line + " ...", w - px(32.0F));
			}

			UiPainter.text(dl, FontWeight.REGULAR, descPx, descX, descY + i * descStep, pal.textDim, line);
		}

		// Bottom row: info pill on the left ("N settings", or the error / reload state) and a chevron on the right.
		float rowCy = y + h - px(24.0F);
		float pillTextPx = font(10.2F);
		String pillText;
		int pillTint;
		int pillIcon;

		if (status.hasError()) {
			pillText = "Error";
			pillTint = pal.error;
			pillIcon = Icons.BUG;
		} else if (status.reloadPending()) {
			pillText = "Reload needed";
			pillTint = pal.warning;
			pillIcon = Icons.HISTORY;
		} else {
			int count = settingCount(d.id());
			pillText = count == 0 ? "No settings" : count + (count == 1 ? " setting" : " settings");
			pillTint = 0;
			pillIcon = Icons.SLIDERS;
		}

		float pillH = px(22.0F);
		float pillIconPx = px(11.5F);
		float pillTw = UiPainter.textWidth(FontWeight.MEDIUM, pillTextPx, pillText);
		float pillW = pillIconPx + px(6.0F) + pillTw + px(18.0F);
		float pillX = x + px(16.0F);
		float pillY = rowCy - pillH * 0.5F;
		float pillR = pillH * 0.5F;
		int pillFill = pillTint != 0 ? UiPainter.withAlpha(pillTint, 0.12F) : pal.pillFill;
		int pillBorder = pillTint != 0 ? UiPainter.withAlpha(pillTint, 0.30F) : pal.pillBorder;
		int pillFg = pillTint != 0 ? pillTint : pal.textDim;
		UiPainter.rect(dl, pillX, pillY, pillW, pillH, pillR, pillFill);
		UiPainter.rectOutline(dl, pillX + px(0.5F), pillY + px(0.5F), pillW - px(1.0F), pillH - px(1.0F), Math.max(0.0F, pillR - px(0.5F)), pillBorder, px(1.0F));
		Icons.draw(dl, pillIcon, pillX + px(9.0F) + pillIconPx * 0.5F, rowCy, pillIconPx, pillFg, px(1.5F));
		UiPainter.text(dl, FontWeight.MEDIUM, pillTextPx, pillX + px(9.0F) + pillIconPx + px(6.0F), rowCy - UiPainter.lineHeight(FontWeight.MEDIUM, pillTextPx) * 0.5F, pillFg, pillText);

		Icons.draw(dl, Icons.CHEVRON_RIGHT, x + w - px(23.0F), rowCy, px(12.0F), hovered ? pal.accent : pal.textFaint, px(1.7F));

		UiPainter.setMasterAlpha(outerAlpha);

		boolean clicked = hit("card#" + d.id(), x, y, w, h);

		if (clicked) {
			if (overToggle) {
				CoreLib.modules().toggle(d.id());
			} else {
				go(Tab.MODULES, d.id());
			}
		} else if (itemRightClicked()) {
			// Right-click opens the module settings, like a click outside the switch.
			go(Tab.MODULES, d.id());
		}
	}

	private void drawAltStripe(float x, float rowY, float w, float rowH) {
		UiPainter.rect(dl, x + px(3.0F), rowY + px(2.0F), w - px(6.0F), rowH - px(4.0F), Math.max(0.0F, panelR() - px(4.0F)), pal.rowAlt);
	}

	private void drawHoverStripe(float x, float rowY, float w, float rowH) {
		UiPainter.rect(dl, x + px(3.0F), rowY + px(2.0F), w - px(6.0F), rowH - px(4.0F), Math.max(0.0F, panelR() - px(4.0F)), pal.rowHover);
	}

	private float drawSectionTitle(String title, float y) {
		float pxSize = font(9.8F);
		String label = title.toUpperCase(Locale.ROOT);
		float lineH = UiPainter.lineHeight(FontWeight.BOLD, pxSize);
		float textY = y + px(4.0F);
		float textX = contentX + px(2.0F);
		UiPainter.text(dl, FontWeight.BOLD, pxSize, textX, textY, pal.textDim, label);
		float tw = UiPainter.textWidth(FontWeight.BOLD, pxSize, label);
		float lineX = textX + tw + px(10.0F);
		float lineW = Math.max(0.0F, contentX + contentW - lineX);

		if (lineW > 0.0F) {
			UiPainter.rect(dl, lineX, textY + lineH * 0.5F, lineW, px(1.0F), px(0.5F), UiPainter.withAlpha(pal.rowBorder, 0.85F));
		}

		return y + px(26.0F);
	}

	private float drawNoticeCard(float y, int color, int iconId, String title, String message, String actionLabel, boolean hasAction) {
		float h = px(58.0F);
		float r = panelR();
		UiPainter.rect(dl, contentX, y, contentW, h, r, UiPainter.withAlpha(color, 0.11F));
		UiPainter.rectOutline(dl, contentX + px(0.6F), y + px(0.6F), contentW - px(1.2F), h - px(1.2F), Math.max(0.0F, r - px(0.6F)), UiPainter.withAlpha(color, 0.32F), px(1.1F));
		UiPainter.circle(dl, contentX + px(28.0F), y + h * 0.5F, px(14.0F), UiPainter.withAlpha(color, 0.16F), UiPainter.withAlpha(color, 0.45F), px(1.3F));
		Icons.draw(dl, iconId, contentX + px(28.0F), y + h * 0.5F, px(16.0F), color, px(1.7F));
		float tx = contentX + px(52.0F);
		float textMax = contentW - px(52.0F) - (hasAction ? px(126.0F) : px(16.0F));
		UiPainter.text(dl, FontWeight.BOLD, font(12.6F), tx, y + px(10.0F), UiPainter.mix(color, pal.text, 0.25F), title);
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), tx, y + px(30.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), message, Math.max(px(60.0F), textMax)));

		if (hasAction && actionLabel != null) {
			float bw = px(104.0F);
			float bh = px(30.0F);

			if (btn("notice#action", contentX + contentW - px(14.0F) - bw, y + (h - bh) * 0.5F, bw, bh, actionLabel, -1, BTN_SOFT, true)) {
				CoreLibImpl impl = CoreLibImpl.get();

				if (impl != null) {
					impl.reloadResources();
				}
			}
		}

		return y + h;
	}

	private void renderModulePage(float top) {
		Module module = selectedModule == null ? null : CoreLib.modules().find(selectedModule).orElse(null);

		if (module == null) {
			go(Tab.MODULES, null);
			return;
		}

		ModuleDescriptor descriptor = module.descriptor();
		ModuleStatus status = CoreLib.modules().status(module.id());
		Config config = CoreLib.modules().config(module.id());
		float curY = top;

		if (status.reloadPending()) {
			curY = drawNoticeCard(curY, pal.warning, Icons.HISTORY, "Reload needed", "This module changed a resource setting. Reload resources to apply it.", "Reload now", true) + px(10.0F);
		}

		if (status.hasError()) {
			curY = drawNoticeCard(curY, pal.error, Icons.BUG, "Last run stopped with an error", status.error() == null ? "" : status.error(), null, false) + px(10.0F);
		}

		if (config == null) {
			UiPainter.text(dl, FontWeight.REGULAR, font(12.5F), contentX, curY + px(8.0F), pal.textDim, "This module has no settings.");
			setMaxScroll(curY + px(44.0F), top);
			return;
		}

		LinkedHashMap<String, List<SettingSpec<?>>> sections = new LinkedHashMap<>();

		for (SettingSpec<?> spec : config.rows()) {
			boolean synthetic = isRowType(spec.type());

			if (synthetic) {
				if (spec.visible() != null && !spec.visible().test(config)) {
					continue;
				}
			} else {
				Setting<?> setting = config.setting(spec.id());

				if (setting == null || !setting.isVisible()) {
					continue;
				}
			}

			if (!matches(spec.label(), spec.description(), spec.category(), synthetic ? "" : spec.id(), descriptor.name())) {
				continue;
			}

			sections.computeIfAbsent(spec.category(), key -> new ArrayList<>()).add(spec);
		}

		List<SettingSpec<?>> general = sections.remove("General");
		boolean generalMatches = matches("Mod Enabled", "Master switch for this module.", "General", descriptor.name());
		boolean drewAnything = false;

		// Settings are full-width rounded tiles in one column: the shell width leaves no room for two.
		float gap = px(12.0F);
		float tileW = contentW;
		float tileH = px(68.0F);

		if (general != null || generalMatches) {
			List<SettingSpec<?>> list = general == null ? List.of() : general;

			if (generalMatches || !list.isEmpty()) {
				curY = drawSectionTitle("General", curY);
				float startY = curY;
				float rowY = curY;

				if (generalMatches) {
					drawModuleToggleRow(contentX, rowY, tileW, tileH, module, status);
					rowY += tileH + gap;
				}

				rowY = drawModuleRows(module, config, list, rowY, tileW, tileH, gap);
				curY = (rowY > startY ? rowY - gap : rowY) + px(16.0F);
				drewAnything = true;
			}
		}

		for (Map.Entry<String, List<SettingSpec<?>>> entry : sections.entrySet()) {
			List<SettingSpec<?>> list = entry.getValue();

			if (list.isEmpty()) {
				continue;
			}

			curY = drawSectionTitle(entry.getKey(), curY);
			float startY = curY;
			float rowY = drawModuleRows(module, config, list, startY, tileW, tileH, gap);
			curY = (rowY > startY ? rowY - gap : rowY) + px(16.0F);
			drewAnything = true;
		}

		if (!drewAnything) {
			UiPainter.text(dl, FontWeight.REGULAR, font(12.5F), contentX, curY + px(10.0F), pal.textDim, "No settings match \"" + search.get().trim() + "\".");
			curY += px(44.0F);
		}

		setMaxScroll(curY - px(10.0F), top);
	}

	private static boolean isRowType(SettingType type) {
		return type == SettingType.BUTTON || type == SettingType.LABEL || type == SettingType.SEPARATOR;
	}

	/** Draws a list of module page rows and returns the top of the next row. */
	private float drawModuleRows(Module module, Config config, List<SettingSpec<?>> rows, float rowY, float w, float tileH, float gap) {
		for (SettingSpec<?> spec : rows) {
			float height = drawModuleRow(module, config, spec, contentX, rowY, w, tileH);

			if (height > 0.0F) {
				rowY += height + gap;
			}
		}

		return rowY;
	}

	/** Draws one module page row and returns its height. */
	private float drawModuleRow(Module module, Config config, SettingSpec<?> spec, float x, float rowY, float w, float tileH) {
		SettingType type = spec.type();

		if (type == SettingType.BUTTON) {
			return drawButtonRow(module, spec, x, rowY, w);
		}

		if (type == SettingType.LABEL) {
			return drawLabelRow(spec, x, rowY, w);
		}

		if (type == SettingType.SEPARATOR) {
			drawSeparatorRow(x, rowY, w);
			return px(1.0F);
		}

		Setting<?> setting = config.setting(spec.id());

		if (setting == null) {
			return 0.0F;
		}

		String editorId = type == SettingType.COLOR ? "cp_" + module.id() + ":" + spec.id() : null;
		float extra = editorId == null ? 0.0F : inlineColorExtra(editorId);
		drawSettingRow(module, config, setting, x, rowY, w, tileH, extra);

		// The open colour editor sits inside the tile, below a divider, and pushes the next row down.
		if (extra > 0.0F && editorId != null && colorEditorOpen(editorId)) {
			float rowBottom = rowY + tileH;
			UiPainter.rect(dl, x + px(18.0F), rowBottom, w - px(36.0F), px(1.0F), 0, pal.divider);
			float ew = inlineColorWidth(w - px(52.0F));
			drawInlineColorEditor(x + w - px(18.0F) - ew, rowBottom + px(INLINE_EDITOR_GAP + INLINE_EDITOR_PAD), ew);
		}

		return tileH + extra;
	}

	/** Draws a button row. A click runs the action on the client thread. */
	private float drawButtonRow(Module module, SettingSpec<?> spec, float x, float rowY, float w) {
		float bh = px(34.0F);
		float fp = font(12.3F);
		String text = spec.label() == null ? "" : spec.label();
		float maxW = Math.max(px(80.0F), w - px(4.0F));
		float bw = Math.min(maxW, Math.max(px(120.0F), UiPainter.textWidth(FontWeight.MEDIUM, fp, text) + px(36.0F)));
		String shown = UiPainter.trim(FontWeight.MEDIUM, fp, text, Math.max(px(20.0F), bw - px(24.0F)));

		if (btn("rowbtn#" + module.id() + "#" + spec.id(), x + px(2.0F), rowY, bw, bh, shown, -1, BTN_SOFT, true)) {
			Runnable action = spec.action();

			if (action != null) {
				try {
					action.run();
				} catch (Throwable throwable) {
					LOGGER.error("Button row {} failed in module {}", spec.id(), module.id(), throwable);
				}
			}
		}

		return bh;
	}

	/** Draws a read-only text line row. */
	private float drawLabelRow(SettingSpec<?> spec, float x, float rowY, float w) {
		String text = spec.label();
		float fp = font(11.6F);

		if (text == null || text.isBlank()) {
			return 0.0F;
		}

		List<String> lines = UiPainter.wrap(FontWeight.REGULAR, fp, text, Math.max(px(40.0F), w - px(36.0F)));
		float lineH = UiPainter.lineHeight(FontWeight.REGULAR, fp);
		float step = lineH * 1.14F;

		for (int i = 0; i < lines.size(); i++) {
			UiPainter.text(dl, FontWeight.REGULAR, fp, x + px(18.0F), rowY + i * step, pal.textDim, lines.get(i));
		}

		return lines.isEmpty() ? 0.0F : (lines.size() - 1) * step + lineH;
	}

	/** Draws a horizontal separator row. */
	private void drawSeparatorRow(float x, float rowY, float w) {
		UiPainter.rect(dl, x + px(2.0F), rowY, w - px(4.0F), px(1.0F), px(0.5F), UiPainter.withAlpha(pal.rowBorder, 0.85F));
	}

	private void drawRowsPanel(float y, float panelH) {
		float r = panelR();
		UiPainter.rect(dl, contentX, y, contentW, panelH, r, pal.rowFill);
		UiPainter.rectOutline(dl, contentX + px(0.5F), y + px(0.5F), contentW - px(1.0F), panelH - px(1.0F), Math.max(0.0F, r - px(0.5F)), pal.rowBorder, px(1.1F));
	}

	private void drawModuleToggleRow(float x, float rowY, float w, float rowH, Module module, ModuleStatus status) {
		boolean tileHover = mouseIn(x, rowY, w, rowH) && windowHovered;
		drawTileFrame(x, rowY, w, rowH, tileHover);

		float labelPx = font(13.6F);
		float descPx = font(11.4F);
		UiPainter.text(dl, FontWeight.MEDIUM, labelPx, x + px(18.0F), rowY + px(12.0F), pal.text, "Mod Enabled");
		UiPainter.text(dl, FontWeight.REGULAR, descPx, x + px(18.0F), rowY + px(36.0F), pal.textDim, "Master switch for this module.");
		float tw = px(42.0F);
		float th = px(23.0F);
		float tx = x + w - px(18.0F) - tw;
		float ty = rowY + (rowH - th) * 0.5F;

		if (toggleControl("mod_toggle#" + module.id(), tx, ty, tw, th, status.enabled(), true)) {
			CoreLib.modules().setEnabled(module.id(), !status.enabled());
		}
	}

	private void drawSettingRow(Module module, Config config, Setting<?> setting, float x, float rowY, float w, float rowH, float extraH) {
		String key = module.id() + ":" + setting.id();
		SettingType type = setting.type();
		boolean tileHover = mouseIn(x, rowY, w, rowH) && windowHovered;
		// The tile grows with the editor so the drop-down card stays inside its own row.
		drawTileFrame(x, rowY, w, rowH + extraH, tileHover);

		float rightX = x + w - px(18.0F);
		float cy = rowY + rowH * 0.5F;
		float sliderW = Math.min(px(240.0F), Math.max(px(150.0F), w * 0.42F));
		float textW = Math.min(px(210.0F), Math.max(px(110.0F), w * 0.34F));
		float reserve = switch (type) {
			case TOGGLE -> px(46.0F);
			case INT_SLIDER, FLOAT_SLIDER -> sliderW + px(14.0F);
			case ENUM, MULTI_SELECT -> px(174.0F);
			case COLOR -> px(98.0F);
			case KEYBIND -> px(150.0F);
			case TEXT -> textW + px(14.0F);
			case LIST -> px(138.0F);
			default -> px(20.0F);
		};

		String desc = setting.description() == null ? "" : setting.description();
		boolean hasDesc = !desc.isBlank();
		float labelPx = font(13.6F);
		float descPx = font(11.4F);
		float labelLineH = UiPainter.lineHeight(FontWeight.MEDIUM, labelPx);
		float labelY = hasDesc ? rowY + px(12.0F) : cy - labelLineH * 0.5F;
		float labelMax = Math.max(px(24.0F), w - px(36.0F) - reserve);
		String label = setting.label();
		boolean modified = !Objects.equals(setting.value(), setting.defaultValue());
		float rawLabelW = UiPainter.textWidth(FontWeight.MEDIUM, labelPx, label);
		float arrowSize = px(18.0F);
		boolean showArrow = modified && rawLabelW + arrowSize + px(8.0F) <= labelMax;
		String shown = UiPainter.trim(FontWeight.MEDIUM, labelPx, label, Math.max(px(20.0F), showArrow ? labelMax - arrowSize - px(6.0F) : labelMax));
		UiPainter.text(dl, FontWeight.MEDIUM, labelPx, x + px(18.0F), labelY, pal.text, shown);

		if (showArrow) {
			float shownW = UiPainter.textWidth(FontWeight.MEDIUM, labelPx, shown);
			float ax = x + px(18.0F) + shownW + px(4.0F);
			float ay = labelY + labelLineH * 0.5F - (arrowSize + px(4.0F)) * 0.5F;

			if (iconBtn("rst#" + key, ax, ay, arrowSize + px(4.0F), Icons.RESET, pal.textFaint, px(12.5F), px(1.5F))) {
				config.reset(setting.id());

				if (type == SettingType.COLOR) {
					Config.ColorValue handle = config.color(setting.id());

					if (handle != null) {
						handle.setAnimation(Config.Animation.STATIC, handle.get());
					}

					// The open editor would show the old colour, so close it with the reset.
					if (colorEditorOpen("cp_" + key)) {
						closeColorEditor();
					}
				}

				return;
			}
		}

		if (hasDesc) {
			float descMax = Math.max(px(24.0F), w - px(36.0F) - reserve + px(8.0F));
			UiPainter.text(dl, FontWeight.REGULAR, descPx, x + px(18.0F), rowY + px(36.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, descPx, desc, descMax));
		}

		switch (type) {
			case TOGGLE -> {
				boolean on = setting.value() instanceof Boolean value && value;

				if (toggleControl("tg#" + key, rightX - px(40.0F), cy - px(11.0F), px(40.0F), px(22.0F), on, true)) {
					rawSet(setting, !on);
				}
			}
			case INT_SLIDER, FLOAT_SLIDER -> drawSliderControl(setting, key, rightX, sliderW, cy);
			case ENUM -> drawEnumControl(setting, key, rightX, cy);
			case MULTI_SELECT -> drawMultiSelectControl(config, setting, key, rightX, cy);
			case COLOR -> drawColorControl(module, config, setting, key, rightX, cy);
			case KEYBIND -> drawKeybindControl(module, setting, key, rightX, cy);
			case TEXT -> drawTextControl(setting, key, rightX, textW, cy);
			case LIST -> drawListControl(setting, key, rightX, cy);
			default -> {
			}
		}
	}

	/** Draws the rounded slider track and round thumb shared by setting sliders and preference sliders. */
	private void drawSliderTrack(float x, float cy, float trackW, float trackH, float t, boolean hovered, boolean active) {
		float trackY = cy - trackH * 0.5F;
		UiPainter.rect(dl, x, trackY, trackW, trackH, trackH * 0.5F, pal.sliderTrack);
		UiPainter.rect(dl, x, trackY, Math.max(trackH, trackW * t), trackH, trackH * 0.5F, pal.accent);
		float tx = x + trackW * t;
		float thumbR = px(8.5F);
		UiPainter.circle(dl, tx, cy + px(1.3F), thumbR, UiPainter.rgba(0, 0, 0, 0.18F), 0, 0);
		UiPainter.circle(dl, tx, cy, thumbR, 0xFFFFFFFF, 0, 0);

		if (hovered || active) {
			UiPainter.circle(dl, tx, cy, thumbR + px(2.0F), 0, UiPainter.withAlpha(pal.accent, 0.55F), px(2.0F));
		}
	}

	/** Draws the small rounded value box to the right of a slider. */
	private void drawSliderValueBox(float rightX, float cy, float w, String text) {
		float boxH = px(28.0F);
		float boxX = rightX - w;
		float boxY = cy - boxH * 0.5F;
		float r = Math.min(px(9.0F), boxH * 0.4F);
		UiPainter.rect(dl, boxX, boxY, w, boxH, r, pal.inputFill);
		UiPainter.rectOutline(dl, boxX + px(0.6F), boxY + px(0.6F), w - px(1.2F), boxH - px(1.2F), Math.max(0.0F, r - px(0.6F)), pal.inputBorder, px(1.1F));
		UiPainter.textCenteredBox(dl, FontWeight.MEDIUM, font(11.5F), boxX, boxY, w, boxH, pal.text, text);
	}

	private void drawSliderControl(Setting<?> setting, String key, float rightX, float totalW, float cy) {
		boolean isInt = setting.type() == SettingType.INT_SLIDER;
		float boxW = px(58.0F);
		float gap = px(10.0F);
		float trackW = totalW - boxW - gap;
		float x = rightX - totalW;
		double min = setting.min();
		double max = setting.max();
		double step = setting.step();

		if (max <= min) {
			max = min + 1.0D;
		}

		double value = ((Number) setting.value()).doubleValue();
		float trackH = px(6.0F);
		boolean clicked = hit("sl#" + key, x - px(6.0F), cy - px(14.0F), trackW + px(12.0F), px(28.0F));
		boolean active = ImGui.isItemActive();
		boolean hovered = ImGui.isItemHovered();

		if (active || (clicked && !active)) {
			double nt = Math.max(0.0D, Math.min(1.0D, (mouseX - x) / trackW));
			double raw = min + nt * (max - min);

			if (step > 0.0D) {
				raw = min + Math.round((raw - min) / step) * step;
			}

			raw = Math.max(min, Math.min(max, raw));

			if (isInt) {
				int iv = (int) Math.round(raw);
				rawSet(setting, iv);
				value = iv;
			} else {
				float fv = (float) raw;
				rawSet(setting, fv);
				value = fv;
			}
		}

		float t = (float) Math.max(0.0D, Math.min(1.0D, (value - min) / (max - min)));
		drawSliderTrack(x, cy, trackW, trackH, t, hovered, active);
		String valueText = isInt ? String.valueOf((int) Math.round(value)) : formatFloat(value, step) + setting.unit();
		drawSliderValueBox(rightX, cy, boxW, valueText);
	}

	private static String formatFloat(double value, double step) {
		int decimals = step >= 1.0D ? 0 : (step >= 0.1D || step <= 0.0D ? 1 : 2);
		return String.format(Locale.ROOT, "%." + decimals + "f", value);
	}

	private boolean dropdownPill(String id, float x, float y, float w, float h, String label, boolean enabled) {
		boolean clicked = hit(id, x, y, w, h);
		boolean hovered = enabled && ImGui.isItemHovered();
		float radius = h * 0.5F;
		UiPainter.rect(dl, x, y, w, h, radius, hovered ? pal.pillHover : pal.pillFill);
		UiPainter.rectOutline(dl, x + px(0.6F), y + px(0.6F), w - px(1.2F), h - px(1.2F), radius, hovered ? UiPainter.lighten(pal.pillBorder, 0.15F) : pal.pillBorder, px(1.2F));
		float fp = font(12.0F);
		UiPainter.text(dl, FontWeight.MEDIUM, fp, x + px(13.0F), y + (h - UiPainter.lineHeight(FontWeight.MEDIUM, fp)) * 0.5F, enabled ? pal.pillText : pal.textFaint, UiPainter.trim(FontWeight.MEDIUM, fp, label, w - px(40.0F)));
		Icons.draw(dl, Icons.CHEVRON_DOWN, x + w - px(15.0F), y + h * 0.5F, px(13.0F), hovered ? pal.accent : pal.textDim, px(1.7F));
		return clicked && enabled;
	}

	private void drawEnumControl(Setting<?> setting, String key, float rightX, float cy) {
		Object value = setting.value();
		String currentName = value instanceof Enum<?> e ? e.name() : String.valueOf(value);
		float pillW = px(160.0F);
		float pillH = px(30.0F);
		float bx = rightX - pillW;
		float by = cy - pillH * 0.5F;
		boolean open = dropdownPill("dd#" + key, bx, by, pillW, pillH, pretty(currentName), true);
		List<String> options = setting.options();
		List<String> labels = new ArrayList<>(options.size());
		int selected = -1;

		for (int i = 0; i < options.size(); i++) {
			labels.add(pretty(options.get(i)));

			if (options.get(i).equalsIgnoreCase(currentName)) {
				selected = i;
			}
		}

		float popupW = px(184.0F);
		optionPopup("dd_" + key, open, rightX - popupW, by + pillH + px(6.0F), popupW, labels, selected, picked -> {
			if (picked >= 0 && picked < options.size()) {
				setEnumValue(setting, options.get(picked));
			}
		});
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private void setEnumValue(Setting<?> setting, String name) {
		try {
			Class<? extends Enum> type = (Class<? extends Enum>) setting.spec().valueClass();
			rawSet(setting, Enum.valueOf(type, name));
		} catch (RuntimeException ignored) {
		}
	}

	private void drawMultiSelectControl(Config config, Setting<?> setting, String key, float rightX, float cy) {
		Config.MultiSelectValue handle = config.multiSelect(setting.id());
		int selectedCount = handle.get().size();
		String summary = selectedCount == 0 ? "None" : selectedCount + " selected";
		float pillW = px(160.0F);
		float pillH = px(30.0F);
		float bx = rightX - pillW;
		float by = cy - pillH * 0.5F;
		boolean open = dropdownPill("ms#" + key, bx, by, pillW, pillH, summary, true);
		List<String> options = setting.options();
		float itemH = px(32.0F);
		float gap = px(2.0F);
		float popupW = px(200.0F);
		float contentH = Math.max(itemH, options.size() * (itemH + gap) - gap);

		if (!popupOpen("ms_" + key, open, rightX - popupW, by + pillH + px(6.0F), popupW, contentH)) {
			return;
		}

		pendingOverlay = (ox, oy, w) -> {
			float fp = font(12.3F);

			for (int i = 0; i < options.size(); i++) {
				String option = options.get(i);
				boolean on = handle.has(option);
				float iy = oy + i * (itemH + gap);
				boolean toggled = hit("ms_opt#" + key + "#" + i, ox, iy, w, itemH);
				boolean hov = ImGui.isItemHovered();

				if (hov) {
					UiPainter.rect(dl, ox, iy, w, itemH, px(8.0F), pal.popupHover);
				}

				float cb = px(17.0F);
				float cbx = ox + px(9.0F);
				float cby = iy + (itemH - cb) * 0.5F;
				UiPainter.rect(dl, cbx, cby, cb, cb, px(5.5F), on ? pal.accent : pal.inputFill);

				if (!on) {
					UiPainter.rectOutline(dl, cbx + px(0.6F), cby + px(0.6F), cb - px(1.2F), cb - px(1.2F), px(5.5F), pal.inputBorder, px(1.1F));
				} else {
					Icons.draw(dl, Icons.CHECK, cbx + cb * 0.5F, cby + cb * 0.5F, px(13.0F), pal.onAccent, px(1.9F));
				}

				UiPainter.text(dl, FontWeight.MEDIUM, fp, ox + px(36.0F), iy + (itemH - UiPainter.lineHeight(FontWeight.MEDIUM, fp)) * 0.5F, pal.text, pretty(option));

				if (toggled) {
					handle.toggle(option);
				}
			}
		};
	}

	private void drawColorControl(Module module, Config config, Setting<?> setting, String key, float rightX, float cy) {
		Config.ColorValue handle = config.color(setting.id());
		float seconds = (Util.getMillis() % 600000L) / 1000.0F;
		int shown = handle != null ? handle.animated(seconds) : (Integer) setting.value();
		int secondary = handle != null ? handle.secondary() : shown;
		Config.Animation animation = handle != null ? handle.animation() : Config.Animation.STATIC;
		float sw = px(58.0F);
		float sh = px(26.0F);
		float sx = rightX - sw;
		float sy = cy - sh * 0.5F;
		float hexPx = font(10.8F);
		UiPainter.textRight(dl, FontWeight.MEDIUM, hexPx, sx - px(9.0F), cy - UiPainter.lineHeight(FontWeight.MEDIUM, hexPx) * 0.5F, pal.textDim, String.format("#%06X", shown & 0xFFFFFF));
		boolean overSwatch = mouseIn(sx, sy, sw, sh) && windowHovered;
		boolean rightClicked = rightHit("csw#" + key, sx, sy, sw, sh);

		if (overSwatch) {
			UiPainter.rectOutline(dl, sx - px(2.5F), sy - px(2.5F), sw + px(5.0F), sh + px(5.0F), px(11.0F), UiPainter.withAlpha(pal.accent, 0.45F), px(1.4F));
		}

		drawColorSwatch(sx, sy, sw, sh, shown, animation, secondary);
		String popupId = "cp_" + key;
		// Right-clicking the swatch drops the editor down inside the row; right-clicking it again closes it.
		toggleColorEditor(popupId, rightClicked, () -> new ColorEditor(popupId, 0, module.id(), setting.id(), null, setting.label()));
	}

	private void drawColorSwatch(float x, float y, float w, float h, int color, Config.Animation animation, int secondary) {
		float radius = px(8.0F);
		UiPainter.rect(dl, x, y, w, h, radius, pal.inputFill);

		if (animation == Config.Animation.GRADIENT) {
			float half = (w - px(6.0F) - px(2.0F)) * 0.5F;
			UiPainter.rect(dl, x + px(3.0F), y + px(3.0F), half, h - px(6.0F), px(5.0F), color);
			UiPainter.rect(dl, x + px(5.0F) + half, y + px(3.0F), half, h - px(6.0F), px(5.0F), secondary);
		} else {
			UiPainter.rect(dl, x + px(3.0F), y + px(3.0F), w - px(6.0F), h - px(6.0F), px(5.5F), color);
		}

		UiPainter.rectOutline(dl, x + px(0.6F), y + px(0.6F), w - px(1.2F), h - px(1.2F), radius, pal.inputBorder, px(1.1F));
	}

	/** Draws the shared keybind button face: rounded pill, keyboard icon and label. */
	private void drawBindFace(float bx, float by, float w, float h, float cy, boolean capturing, boolean conflict, boolean hovered, boolean unbound, String label) {
		int bg = capturing ? UiPainter.withAlpha(pal.accent, 0.16F) : (hovered ? pal.pillHover : pal.pillFill);
		int border = capturing ? pal.accent : (conflict ? UiPainter.withAlpha(pal.warning, 0.70F) : (hovered ? UiPainter.lighten(pal.pillBorder, 0.15F) : pal.pillBorder));
		int fg = capturing ? pal.accent : (unbound ? pal.textDim : pal.text);
		float radius = h * 0.5F;
		UiPainter.rect(dl, bx, by, w, h, radius, bg);
		UiPainter.rectOutline(dl, bx + px(0.6F), by + px(0.6F), w - px(1.2F), h - px(1.2F), radius, border, px(1.2F));
		float fp = font(11.8F);
		float iconPx = px(14.0F);
		float tw = UiPainter.textWidth(FontWeight.MEDIUM, fp, label);
		float total = iconPx + px(6.0F) + tw;
		float sx = bx + (w - total) * 0.5F;
		Icons.draw(dl, Icons.KEYBOARD, sx + iconPx * 0.5F, cy, iconPx, fg, px(1.5F));
		UiPainter.text(dl, FontWeight.MEDIUM, fp, sx + iconPx + px(6.0F), cy - UiPainter.lineHeight(FontWeight.MEDIUM, fp) * 0.5F, fg, label);
	}

	private void drawKeybindControl(Module module, Setting<?> setting, String key, float rightX, float cy) {
		Keybind bind = CoreLib.keybinds().find(module.id(), setting.id()).orElse(null);
		Bind current = bind != null ? bind.bind() : (Bind) setting.value();
		boolean capturing = bind != null && capturingBind == bind;
		float pillW = px(132.0F);
		float pillH = px(28.0F);
		float bx = rightX - pillW;
		float by = cy - pillH * 0.5F;
		boolean clicked = hit("kb#" + key, bx, by, pillW, pillH);
		boolean hovered = ImGui.isItemHovered();
		boolean conflict = bind != null && !capturing && hasBindConflict(bind);
		drawBindFace(bx, by, pillW, pillH, cy, capturing, conflict, hovered, current.isUnbound(), capturing ? "Press a key..." : current.displayName());

		if (conflict) {
			Icons.draw(dl, Icons.INFO, bx - px(12.0F), cy, px(14.0F), pal.warning, px(1.6F));
		}

		if (clicked) {
			if (capturing) {
				endCapture();
			} else if (bind != null) {
				beginCapture(bind);
			}
		}
	}

	private void drawTextControl(Setting<?> setting, String key, float rightX, float inputW, float cy) {
		float ih = px(28.0F);
		float ix = rightX - inputW;
		float iy = cy - ih * 0.5F;
		String current = String.valueOf(setting.value());
		ImString buffer = textBuffers.computeIfAbsent(key, ignored -> new ImString(current, 256));

		if (!key.equals(activeTextKey) && !buffer.get().equals(current)) {
			buffer.set(current);
		}

		boolean changed = textInput("tx#" + key, ix, iy, inputW, ih, buffer, "Type here...", font(11.8F), true);
		boolean active = ImGui.isItemActive();

		if (active) {
			activeTextKey = key;
		} else if (key.equals(activeTextKey)) {
			activeTextKey = "";
		}

		if (changed) {
			rawSet(setting, buffer.get());
		}
	}

	private void drawListControl(Setting<?> setting, String key, float rightX, float cy) {
		int count = setting.value() instanceof java.util.Collection<?> collection ? collection.size() : 0;
		String label = count == 0 ? "Empty" : count + (count == 1 ? " item" : " items");
		float pillW = px(124.0F);
		float pillH = px(28.0F);
		float bx = rightX - pillW;
		float by = cy - pillH * 0.5F;
		boolean open = dropdownPill("ls#" + key, bx, by, pillW, pillH, label, true);
		String popupId = "le_" + key;
		float popupW = px(240.0F);
		float contentH = listEditorHeight(count);

		if (!popupOpen(popupId, open, rightX - popupW, by + pillH + px(6.0F), popupW, contentH)) {
			return;
		}

		if (listEditor == null || !listEditor.popupId.equals(popupId)) {
			listEditor = new ListEditor(popupId, key);
		}

		ListEditor editor = listEditor;
		pendingOverlay = (ox, oy, w) -> drawListEditor(editor, setting, ox, oy, w);
	}

	private float listEditorHeight(int itemCount) {
		float y = itemCount == 0 ? px(28.0F) : itemCount * px(30.0F);
		return y + px(4.0F) + px(28.0F) + px(4.0F);
	}

	private void drawListEditor(ListEditor editor, Setting<?> setting, float ox, float oy, float w) {
		List<String> items = new ArrayList<>();

		if (setting.value() instanceof java.util.Collection<?> collection) {
			for (Object element : collection) {
				items.add(String.valueOf(element));
			}
		}

		float fp = font(12.2F);
		float rowH = px(30.0F);
		float y = oy;

		if (items.isEmpty()) {
			UiPainter.text(dl, FontWeight.REGULAR, font(11.5F), ox + px(6.0F), y + px(6.0F), pal.textFaint, "No items yet.");
			y += px(28.0F);
		}

		for (int i = 0; i < items.size(); i++) {
			String item = items.get(i);
			float iy = y;
			boolean remove = iconBtn("le_del#" + i, ox + w - px(26.0F), iy + (rowH - px(24.0F)) * 0.5F, px(24.0F), Icons.TRASH, pal.textDim, px(13.0F), px(1.5F));
			UiPainter.text(dl, FontWeight.MEDIUM, fp, ox + px(8.0F), iy + (rowH - UiPainter.lineHeight(FontWeight.MEDIUM, fp)) * 0.5F, pal.text, UiPainter.trim(FontWeight.MEDIUM, fp, item, w - px(46.0F)));

			if (remove) {
				List<String> next = new ArrayList<>(items);
				next.remove(i);
				rawSet(setting, next);
				return;
			}

			y += rowH;
		}

		float addY = y + px(4.0F);
		float addBtnW = px(62.0F);
		float inputW = Math.max(px(60.0F), w - addBtnW - px(8.0F));
		textInput("le_new", ox + px(2.0F), addY, inputW, px(28.0F), editor.input, "Add item...", font(11.5F), true);

		if (btn("le_add", ox + px(2.0F) + inputW + px(6.0F), addY, addBtnW, px(28.0F), "Add", -1, BTN_SOFT, true)) {
			String text = editor.input.get().trim();

			if (!text.isEmpty() && !items.contains(text)) {
				List<String> next = new ArrayList<>(items);
				next.add(text);
				rawSet(setting, next);
				editor.input.set("");
			}
		}

	}

	// ------------------------------------------------------------------
	// Color editor (drops down inside rows and panels)
	// ------------------------------------------------------------------

	private boolean colorEditorOpen(String popupId) {
		return colorEditor != null && colorEditor.popupId.equals(popupId);
	}

	private void closeColorEditor() {
		colorEditor = null;
	}

	/** Opens the editor for a swatch, or closes it when its own swatch is right-clicked again. */
	private void toggleColorEditor(String popupId, boolean rightClicked, Supplier<ColorEditor> factory) {
		if (!rightClicked || suppressHits || activePopup != null) {
			return;
		}

		if (colorEditorOpen(popupId)) {
			closeColorEditor();
			return;
		}

		ColorEditor created = factory.get();

		if (created != null) {
			colorEditor = created;
			loadColorEditor(created);
		}
	}

	/** Extra height a row needs while its colour editor is open, including the gap and the card padding. */
	private float inlineColorExtra(String popupId) {
		return colorEditorOpen(popupId) ? px(INLINE_EDITOR_GAP + INLINE_EDITOR_PAD * 2.0F + INLINE_EDITOR_BOTTOM) + colorEditorHeight(colorEditor) : 0.0F;
	}

	/** Width of an inline colour editor: at most 320 px, and never wider than the available space. */
	private float inlineColorWidth(float available) {
		return Math.min(px(320.0F), Math.max(px(170.0F), available));
	}

	/** Draws the open colour editor as a card at x (editor content left) and y (editor content top). */
	private void drawInlineColorEditor(float x, float y, float w) {
		ColorEditor ed = colorEditor;

		if (ed == null) {
			return;
		}

		float eh = colorEditorHeight(ed);
		float pad = px(INLINE_EDITOR_PAD);
		UiPainter.rect(dl, x - px(8.0F), y - pad, w + px(16.0F), eh + pad * 2.0F, px(12.0F), pal.popupFill);
		UiPainter.rectOutline(dl, x - px(7.4F), y - pad + px(0.6F), w + px(14.8F), eh + pad * 2.0F - px(1.2F), px(11.4F), pal.popupBorder, px(1.1F));
		drawColorEditor(ed, x, y, w);
	}

	private static boolean slotIsSecondary(ColorEditor ed) {
		return ed.allowAnimation && ed.animation == Config.Animation.GRADIENT && ed.secondaryActive;
	}

	private void loadColorEditor(ColorEditor ed) {
		int argb;
		int secondary = 0;
		Config.Animation animation = Config.Animation.STATIC;
		boolean allowAnimation = false;

		if (ed.kind == 0) {
			Config config = CoreLib.modules().config(ed.moduleId);
			Config.ColorValue handle = config == null || ed.settingId == null ? null : config.color(ed.settingId);
			argb = handle != null ? handle.get() : pal.accent;

			if (handle != null) {
				secondary = handle.secondary();
				animation = handle.animation();
				allowAnimation = true;
			}
		} else if (ed.kind == 1) {
			argb = CoreLib.themes().current().accent();
		} else {
			Social.RelationList list = CoreLib.social().list(ed.listId);
			argb = list == null ? pal.accent : list.color();
		}

		ed.allowAnimation = allowAnimation;
		ed.primary = argb;
		ed.secondary = secondary == 0 ? argb : secondary;
		ed.animation = animation;
		ed.secondaryActive = false;

		if (ed.kind == 2 && !Social.FRIEND_LIST.equals(ed.listId) && !Social.ENEMY_LIST.equals(ed.listId) && !Social.NEUTRAL_LIST.equals(ed.listId)) {
			colorResetDefaults.putIfAbsent(ed.popupId, argb);
		}

		loadEditorFromSlot(ed);
	}

	private void loadEditorFromSlot(ColorEditor ed) {
		int argb = slotIsSecondary(ed) ? ed.secondary : ed.primary;
		float[] hsv = rgbToHsv(argb);
		ed.h = hsv[0];
		ed.sat = hsv[1];
		ed.val = hsv[2];
		ed.alpha = ed.kind == 0 ? UiPainter.alphaOf(argb) / 255.0F : 1.0F;
		ed.hex.set(String.format("%06X", argb & 0xFFFFFF));
	}

	private int editorSlotArgb(ColorEditor ed) {
		int rgb = hsvToRgb(ed.h, ed.sat, ed.val);
		int alpha = ed.kind == 0 ? Math.round(UiPainter.clamp(ed.alpha) * 255.0F) : 255;
		return (alpha << 24) | rgb;
	}

	private void storeEditorSlot(ColorEditor ed, int argb) {
		if (slotIsSecondary(ed)) {
			ed.secondary = argb;
		} else {
			ed.primary = argb;
		}
	}

	private void editorSlotEdited(ColorEditor ed) {
		int argb = editorSlotArgb(ed);
		storeEditorSlot(ed, argb);
		ed.hex.set(String.format("%06X", argb & 0xFFFFFF));
		applyEditor(ed);
	}

	private void applyEditor(ColorEditor ed) {
		if (ed.kind == 0) {
			Config config = CoreLib.modules().config(ed.moduleId);

			if (config != null && ed.settingId != null) {
				Config.ColorValue handle = config.color(ed.settingId);
				handle.set(ed.primary);

				if (ed.allowAnimation) {
					handle.setAnimation(ed.animation, ed.secondary);
				}
			}
		} else if (ed.kind == 1) {
			CoreLib.themes().setAccent(ed.primary | 0xFF000000);
		} else if (ed.kind == 2) {
			CoreLib.social().setListColor(ed.listId, ed.primary | 0xFF000000);
		}
	}

	private void resetColorEditor(ColorEditor ed) {
		if (ed.kind == 0) {
			Config config = CoreLib.modules().config(ed.moduleId);

			if (config != null && ed.settingId != null) {
				config.reset(ed.settingId);
				Config.ColorValue handle = config.color(ed.settingId);

				if (handle != null) {
					handle.setAnimation(Config.Animation.STATIC, handle.get());
				}
			}
		} else if (ed.kind == 1) {
			CoreLib.themes().clearAccentOverride();
		} else if (ed.kind == 2) {
			int color;

			if (Social.FRIEND_LIST.equals(ed.listId)) {
				color = 0xFF58D68D;
			} else if (Social.ENEMY_LIST.equals(ed.listId)) {
				color = 0xFFFF5C6C;
			} else if (Social.NEUTRAL_LIST.equals(ed.listId)) {
				color = 0xFF8C9BB3;
			} else {
				color = colorResetDefaults.getOrDefault(ed.popupId, ed.primary | 0xFF000000);
			}

			CoreLib.social().setListColor(ed.listId, color | 0xFF000000);
		}

		ed.secondaryActive = false;
		loadColorEditor(ed);
	}

	private float colorEditorHeight(ColorEditor ed) {
		float h = px(25.0F);

		if (ed.allowAnimation) {
			h += px(26.0F) + px(8.0F);
		}

		h += px(126.0F) + px(10.0F);

		if (ed.kind == 0) {
			h += px(12.0F) + px(10.0F);
		}

		if (ed.allowAnimation && ed.animation == Config.Animation.GRADIENT) {
			h += px(26.0F) + px(10.0F);
		}

		h += px(28.0F) + px(8.0F);
		h += px(22.0F) + px(6.0F);
		return h;
	}

	private void drawColorEditor(ColorEditor ed, float ox, float oy, float w) {
		float y = oy;
		UiPainter.text(dl, FontWeight.BOLD, font(12.8F), ox + px(2.0F), y + px(2.0F), pal.text, ed.title == null || ed.title.isBlank() ? "Color" : UiPainter.trim(FontWeight.BOLD, font(12.8F), ed.title, w - px(86.0F)));
		String slotLabel = slotIsSecondary(ed) ? "Secondary" : (ed.allowAnimation && ed.animation == Config.Animation.GRADIENT ? "Primary" : (ed.allowAnimation && ed.animation == Config.Animation.RAINBOW ? "Base" : "Color"));
		UiPainter.textRight(dl, FontWeight.MEDIUM, font(10.8F), ox + w - px(2.0F), y + px(4.0F), pal.textFaint, slotLabel);
		y += px(25.0F);

		if (ed.allowAnimation) {
			float segH = px(26.0F);
			String[] names = {"Static", "Rainbow", "Gradient"};
			Config.Animation[] modes = {Config.Animation.STATIC, Config.Animation.RAINBOW, Config.Animation.GRADIENT};
			float segW = w / 3.0F;
			float segR = segH * 0.5F;
			float segInset = px(2.0F);
			float segItemR = Math.max(px(2.0F), segR - segInset);
			UiPainter.rect(dl, ox, y, w, segH, segR, pal.inputFill);

			for (int i = 0; i < 3; i++) {
				float sx = ox + i * segW;
				boolean selected = ed.animation == modes[i];
				float inset = segInset;
				boolean clicked = hit("cedit_mode#" + i, sx + inset, y + inset, segW - inset * 2.0F, segH - inset * 2.0F);

				if (selected) {
					UiPainter.rect(dl, sx + inset, y + inset, segW - inset * 2.0F, segH - inset * 2.0F, segItemR, pal.accent);
				}

				UiPainter.textCenteredBox(dl, FontWeight.MEDIUM, font(11.2F), sx, y, segW, segH, selected ? pal.onAccent : pal.textDim, names[i]);

				if (clicked && !selected) {
					ed.animation = modes[i];
					ed.secondaryActive = false;
					loadEditorFromSlot(ed);
					applyEditor(ed);
				}
			}

			y += segH + px(8.0F);
		}

		float svH = px(126.0F);
		float hueW = px(14.0F);
		float svW = w - hueW - px(8.0F);
		int hueRgb = hsvToRgb(ed.h, 1.0F, 1.0F);
		dl.addRectFilledMultiColor(ox, y, ox + svW, y + svH, UiPainter.imgui(0xFFFFFFFF), UiPainter.imgui(0xFF000000 | hueRgb), UiPainter.imgui(0xFF000000), UiPainter.imgui(0xFF000000));
		UiPainter.rectOutline(dl, ox + px(0.5F), y + px(0.5F), svW - px(1.0F), svH - px(1.0F), px(7.0F), pal.popupBorder, px(1.0F));
		boolean svClicked = hit("cedit_sv", ox, y, svW, svH);
		boolean svActive = ImGui.isItemActive();

		if (svActive || svClicked) {
			ed.sat = UiPainter.clamp((mouseX - ox) / svW);
			ed.val = 1.0F - UiPainter.clamp((mouseY - y) / svH);
			editorSlotEdited(ed);
		}

		float hx = ox + w - hueW;
		float segH = svH / 6.0F;

		for (int i = 0; i < 6; i++) {
			int c0 = 0xFF000000 | hsvToRgb(i * 60.0F, 1.0F, 1.0F);
			int c1 = 0xFF000000 | hsvToRgb((i + 1) * 60.0F, 1.0F, 1.0F);
			dl.addRectFilledMultiColor(hx, y + i * segH, hx + hueW, y + (i + 1) * segH, UiPainter.imgui(c0), UiPainter.imgui(c0), UiPainter.imgui(c1), UiPainter.imgui(c1));
		}

		UiPainter.rectOutline(dl, hx + px(0.5F), y + px(0.5F), hueW - px(1.0F), svH - px(1.0F), px(7.0F), pal.popupBorder, px(1.1F));
		boolean hueClicked = hit("cedit_hue", hx - px(4.0F), y, hueW + px(8.0F), svH);
		boolean hueActive = ImGui.isItemActive();

		if (hueActive || hueClicked) {
			ed.h = UiPainter.clamp((mouseY - y) / svH) * 359.9F;
			editorSlotEdited(ed);
		}

		float mx = ox + ed.sat * svW;
		float my = y + (1.0F - ed.val) * svH;
		UiPainter.circle(dl, mx, my, px(7.0F), 0, UiPainter.rgba(0, 0, 0, 0.45F), px(3.0F));
		UiPainter.circle(dl, mx, my, px(7.0F), 0, 0xFFFFFFFF, px(1.8F));
		float hy = y + (ed.h / 360.0F) * svH;
		UiPainter.rect(dl, hx - px(3.0F), hy - px(2.0F), hueW + px(6.0F), px(4.0F), px(2.0F), 0xFFFFFFFF);
		UiPainter.rectOutline(dl, hx - px(2.5F), hy - px(1.5F), hueW + px(5.0F), px(3.0F), px(1.5F), UiPainter.rgba(0, 0, 0, 0.45F), px(1.0F));
		y += svH + px(10.0F);

		if (ed.kind == 0) {
			float ah = px(12.0F);
			float ahR = ah * 0.5F;
			int opaque = 0xFF000000 | hsvToRgb(ed.h, ed.sat, ed.val);
			int clear = opaque & 0x00FFFFFF;
			UiPainter.rect(dl, ox, y, w, ah, ahR, UiPainter.rgba(255, 255, 255, 0.45F));
			dl.addRectFilledMultiColor(ox, y, ox + w, y + ah, UiPainter.imgui(clear), UiPainter.imgui(opaque), UiPainter.imgui(opaque), UiPainter.imgui(clear));
			UiPainter.rectOutline(dl, ox + px(0.5F), y + px(0.5F), w - px(1.0F), ah - px(1.0F), Math.max(0.0F, ahR - px(0.5F)), pal.inputBorder, px(1.0F));
			boolean aClicked = hit("cedit_alpha", ox, y - px(4.0F), w, ah + px(8.0F));
			boolean aActive = ImGui.isItemActive();

			if (aActive || aClicked) {
				ed.alpha = UiPainter.clamp((mouseX - ox) / w);
				editorSlotEdited(ed);
			}

			float ax = ox + UiPainter.clamp(ed.alpha) * w;
			UiPainter.circle(dl, ax, y + ah * 0.5F + px(1.0F), px(6.0F), UiPainter.rgba(0, 0, 0, 0.18F), 0, 0);
			UiPainter.circle(dl, ax, y + ah * 0.5F, px(6.0F), 0xFFFFFFFF, 0, 0);
			y += ah + px(10.0F);
		}

		if (ed.allowAnimation && ed.animation == Config.Animation.GRADIENT) {
			float sh = px(26.0F);
			float halfW = (w - px(6.0F)) * 0.5F;

			for (int i = 0; i < 2; i++) {
				boolean second = i == 1;
				float sx = ox + i * (halfW + px(6.0F));
				boolean selected = ed.secondaryActive == second;
				boolean clicked = hit("cedit_slot#" + i, sx, y, halfW, sh);
				float slotR = sh * 0.5F;
				UiPainter.rect(dl, sx, y, halfW, sh, slotR, selected ? UiPainter.withAlpha(pal.accent, 0.16F) : pal.inputFill);
				UiPainter.rectOutline(dl, sx + px(0.6F), y + px(0.6F), halfW - px(1.2F), sh - px(1.2F), Math.max(0.0F, slotR - px(0.6F)), selected ? pal.accent : pal.inputBorder, px(1.2F));
				UiPainter.rect(dl, sx + px(8.0F), y + px(7.0F), px(12.0F), px(12.0F), px(4.0F), second ? ed.secondary : ed.primary);
				float fp2 = font(11.3F);
				UiPainter.text(dl, FontWeight.MEDIUM, fp2, sx + px(26.0F), y + (sh - UiPainter.lineHeight(FontWeight.MEDIUM, fp2)) * 0.5F, selected ? pal.text : pal.textDim, second ? "Secondary" : "Primary");

				if (clicked && !selected) {
					ed.secondaryActive = second;
					loadEditorFromSlot(ed);
				}
			}

			y += sh + px(10.0F);
		}

		float rowH = px(28.0F);
		float hp = font(11.0F);
		float resetW = px(70.0F);
		float hexW = Math.max(px(64.0F), w - px(36.0F) - resetW - px(8.0F));
		UiPainter.text(dl, FontWeight.MEDIUM, hp, ox + px(2.0F), y + (rowH - UiPainter.lineHeight(FontWeight.MEDIUM, hp)) * 0.5F, pal.textDim, "Hex");
		boolean hexChanged = textInput("cedit_hex", ox + px(36.0F), y, hexW, rowH, ed.hex, "RRGGBB", font(11.5F), true);
		boolean hexActive = ImGui.isItemActive();

		if (hexChanged) {
			String raw = ed.hex.get().trim();

			if (raw.startsWith("#")) {
				raw = raw.substring(1);
				ed.hex.set(raw);
			}

			if (raw.length() == 6 && raw.matches("[0-9a-fA-F]{6}")) {
				int rgb = Integer.parseInt(raw, 16);
				int alpha = ed.kind == 0 ? Math.round(UiPainter.clamp(ed.alpha) * 255.0F) : 255;
				int argb = (alpha << 24) | rgb;
				storeEditorSlot(ed, argb);
				float[] hsv = rgbToHsv(rgb);
				ed.h = hsv[0];
				ed.sat = hsv[1];
				ed.val = hsv[2];
				applyEditor(ed);
			}
		}

		if (!hexActive) {
			String canonical = String.format("%06X", (slotIsSecondary(ed) ? ed.secondary : ed.primary) & 0xFFFFFF);

			if (!ed.hex.get().equalsIgnoreCase(canonical)) {
				ed.hex.set(canonical);
			}
		}

		if (btn("cedit_reset", ox + w - resetW, y, resetW, rowH, "Reset", Icons.RESET, BTN_GHOST, true)) {
			resetColorEditor(ed);
		}

		y += rowH + px(8.0F);
		float ph = px(22.0F);
		UiPainter.rect(dl, ox, y, w, ph, px(7.0F), pal.inputFill);

		if (ed.allowAnimation && ed.animation == Config.Animation.GRADIENT) {
			float half = (w - px(12.0F)) * 0.5F;
			UiPainter.rect(dl, ox + px(3.0F), y + px(3.0F), half, ph - px(6.0F), px(4.5F), ed.primary);
			UiPainter.rect(dl, ox + px(9.0F) + half, y + px(3.0F), half, ph - px(6.0F), px(4.5F), ed.secondary);
		} else {
			UiPainter.rect(dl, ox + px(3.0F), y + px(3.0F), w - px(6.0F), ph - px(6.0F), px(5.0F), editorSlotArgb(ed));
		}

		UiPainter.rectOutline(dl, ox + px(0.6F), y + px(0.6F), w - px(1.2F), ph - px(1.2F), px(7.0F), pal.inputBorder, px(1.1F));
	}

	private static float[] rgbToHsv(int argb) {
		float r = ((argb >> 16) & 0xFF) / 255.0F;
		float g = ((argb >> 8) & 0xFF) / 255.0F;
		float b = (argb & 0xFF) / 255.0F;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float d = max - min;
		float h;

		if (d <= 0.00001F) {
			h = 0.0F;
		} else if (max == r) {
			h = 60.0F * (((g - b) / d) % 6.0F);
		} else if (max == g) {
			h = 60.0F * (((b - r) / d) + 2.0F);
		} else {
			h = 60.0F * (((r - g) / d) + 4.0F);
		}

		if (h < 0.0F) {
			h += 360.0F;
		}

		float s = max <= 0.0F ? 0.0F : d / max;
		return new float[]{h, s, max};
	}

	private static int hsvToRgb(float h, float s, float v) {
		float c = v * s;
		float hh = (((h % 360.0F) + 360.0F) % 360.0F) / 60.0F;
		float x = c * (1.0F - Math.abs(hh % 2.0F - 1.0F));
		float r = 0.0F;
		float g = 0.0F;
		float b = 0.0F;

		switch ((int) hh) {
			case 0 -> { r = c; g = x; }
			case 1 -> { r = x; g = c; }
			case 2 -> { g = c; b = x; }
			case 3 -> { g = x; b = c; }
			case 4 -> { r = x; b = c; }
			default -> { r = c; b = x; }
		}

		float m = v - c;
		int ri = Math.max(0, Math.min(255, Math.round((r + m) * 255.0F)));
		int gi = Math.max(0, Math.min(255, Math.round((g + m) * 255.0F)));
		int bi = Math.max(0, Math.min(255, Math.round((b + m) * 255.0F)));
		return (ri << 16) | (gi << 8) | bi;
	}

	// ------------------------------------------------------------------
	// Keybinds page
	// ------------------------------------------------------------------

	private void renderKeysPage(float top) {
		float y = top;
		float rowH = px(54.0F);
		float mirrorR = panelR();
		UiPainter.rect(dl, contentX, y, contentW, rowH, mirrorR, pal.rowFill);
		UiPainter.rectOutline(dl, contentX + px(0.5F), y + px(0.5F), contentW - px(1.0F), rowH - px(1.0F), Math.max(0.0F, mirrorR - px(0.5F)), pal.rowBorder, px(1.1F));

		if (mouseIn(contentX, y, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, y, contentW, rowH);
		}

		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), y + px(9.0F), pal.text, "Mirror binds in vanilla Controls");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), y + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Shows Core Lib binds in Minecraft's Controls screen and syncs rebinds in both directions.", contentW - px(86.0F)));
		boolean mirror = CoreLib.keybinds().mirrorInVanilla();

		if (toggleControl("keys#mirror", contentX + contentW - px(16.0F) - px(40.0F), y + (rowH - px(22.0F)) * 0.5F, px(40.0F), px(22.0F), mirror, true)) {
			CoreLib.keybinds().setMirrorInVanilla(!mirror);
		}

		y += rowH + px(20.0F);
		LinkedHashMap<String, List<Keybind>> groups = new LinkedHashMap<>();

		for (Keybind bind : CoreLib.keybinds().all()) {
			String moduleName = moduleName(bind.moduleId());

			if (!matches(bind.name(), bind.description(), moduleName, bind.bind().displayName())) {
				continue;
			}

			groups.computeIfAbsent(bind.moduleId(), ignored -> new ArrayList<>()).add(bind);
		}

		if (groups.isEmpty()) {
			UiPainter.text(dl, FontWeight.REGULAR, font(12.5F), contentX, y + px(4.0F), pal.textDim, "No keybinds match \"" + search.get().trim() + "\".");
			y += px(36.0F);
		}

		for (Map.Entry<String, List<Keybind>> entry : groups.entrySet()) {
			String moduleName = moduleName(entry.getKey());
			List<Keybind> list = entry.getValue();
			float titlePx = font(14.4F);
			UiPainter.text(dl, FontWeight.BOLD, titlePx, contentX + px(2.0F), y, pal.text, moduleName);
			float titleW = UiPainter.textWidth(FontWeight.BOLD, titlePx, moduleName);
			chip(contentX + px(2.0F) + titleW + px(10.0F), y + px(1.0F), String.valueOf(list.size()), font(10.2F), pal.textDim, UiPainter.withAlpha(pal.textDim, 0.12F), UiPainter.withAlpha(pal.textDim, 0.20F), px(8.0F), px(18.0F));
			y += px(27.0F);
			float panelH = 0.0F;

			for (Keybind bind : list) {
				panelH += bindRowHeight(bind);
			}

			drawRowsPanel(y, panelH);
			float ry = y;
			int alt = 0;

			for (Keybind bind : list) {
				float rh = bindRowHeight(bind);
				drawBindRow(bind, contentX, ry, contentW, rh, alt++);
				ry += rh;
			}

			y += panelH + px(18.0F);
		}

		setMaxScroll(y - px(8.0F), top);
	}

	private String moduleName(String moduleId) {
		return CoreLib.modules().find(moduleId).map(module -> module.descriptor().name()).orElse(moduleId.equals("corelib") ? "Core Lib" : pretty(moduleId));
	}

	private float bindRowHeight(Keybind bind) {
		return bind.description() != null && !bind.description().isBlank() ? px(54.0F) : px(46.0F);
	}

	private void drawBindRow(Keybind bind, float x, float rowY, float w, float rowH, int alt) {
		String key = bind.moduleId() + ":" + bind.id();

		if (alt % 2 == 1) {
			drawAltStripe(x, rowY, w, rowH);
		}

		if (mouseIn(x, rowY, w, rowH) && windowHovered) {
			drawHoverStripe(x, rowY, w, rowH);
		}

		boolean capturing = capturingBind == bind;
		boolean conflict = !capturing && hasBindConflict(bind);
		float rightX = x + w - px(16.0F);
		float cy = rowY + rowH * 0.5F;
		float pillW = px(152.0F);
		float pillH = px(28.0F);
		float reserve = pillW + px(26.0F);
		String desc = bind.description() == null ? "" : bind.description();
		boolean hasDesc = !desc.isBlank();
		float namePx = font(13.2F);
		float nameY = hasDesc ? rowY + px(9.0F) : cy - UiPainter.lineHeight(FontWeight.MEDIUM, namePx) * 0.5F;
		float nameMax = Math.max(px(40.0F), w - px(32.0F) - reserve - (conflict ? px(70.0F) : 0.0F));
		String name = UiPainter.trim(FontWeight.MEDIUM, namePx, bind.name(), nameMax);
		UiPainter.text(dl, FontWeight.MEDIUM, namePx, x + px(16.0F), nameY, pal.text, name);

		if (conflict) {
			float nameW = UiPainter.textWidth(FontWeight.MEDIUM, namePx, name);
			float ch = px(19.0F);
			float chipX = x + px(16.0F) + nameW + px(9.0F);
			float chipY = hasDesc ? nameY + px(2.0F) : cy - ch * 0.5F;
			chip(chipX, chipY, "Conflict", font(10.0F), pal.warning, UiPainter.withAlpha(pal.warning, 0.15F), UiPainter.withAlpha(pal.warning, 0.28F), px(8.0F), ch);
		}

		if (hasDesc) {
			UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), x + px(16.0F), rowY + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), desc, w - px(32.0F) - reserve));
		}

		drawBindPill("kbrow#" + key, bind, rightX, cy, pillW, pillH, capturing, conflict);
	}

	/** @return true when another Core Lib bind or a non-Core-Lib keybind in Minecraft Controls uses the same key */
	private static boolean hasBindConflict(Keybind bind) {
		if (bind == null) {
			return false;
		}

		if (bind.conflicts()) {
			return true;
		}

		CoreLibImpl impl = CoreLibImpl.get();
		return impl != null && impl.keybindManager().hasVanillaConflict(bind);
	}

	private void drawBindPill(String id, Keybind bind, float rightX, float cy, float pillW, float pillH, boolean capturing, boolean conflict) {
		Bind current = bind.bind();
		float bx = rightX - pillW;
		float by = cy - pillH * 0.5F;
		boolean clicked = hit(id, bx, by, pillW, pillH);
		boolean hovered = ImGui.isItemHovered();
		drawBindFace(bx, by, pillW, pillH, cy, capturing, conflict, hovered, current.isUnbound(), capturing ? "Press a key..." : current.displayName());

		if (clicked) {
			if (capturing) {
				endCapture();
			} else {
				beginCapture(bind);
			}
		}
	}

	// ------------------------------------------------------------------
	// Social page (Teams panel)
	// ------------------------------------------------------------------

	private void renderSocialPage(float top) {
		float y = top;
		Social social = CoreLib.social();
		List<Social.RelationList> lists = social.lists();
		List<Social.Entry> allEntries = social.entries();

		if (social.list(socialListId) == null) {
			socialListId = Social.FRIEND_LIST;
		}

		// Teams are the custom lists of the social manager. Every mod that calls
		// CoreLib.social() can read them; registerTeamUser() feeds the "Used by" row.
		List<Social.RelationList> teams = new ArrayList<>();
		List<Social.RelationList> visibleTeams = new ArrayList<>();

		for (Social.RelationList list : lists) {
			if (!list.builtin()) {
				teams.add(list);

				if (matches(list.name())) {
					visibleTeams.add(list);
				}
			}
		}

		List<String> teamUsers = social.teamUsers();
		Map<String, List<String>> membersByList = new HashMap<>();

		for (Social.Entry entry : allEntries) {
			membersByList.computeIfAbsent(entry.listId(), listId -> new ArrayList<>()).add(entry.name());
		}

		// Section heading
		y = drawSectionTitle("Teams", y);

		float teamLabelPx = font(13.2F);
		float teamLabelLH = UiPainter.lineHeight(FontWeight.MEDIUM, teamLabelPx);
		float teamsListTop = y + px(42.0F) + (socialCreatingTeam ? px(40.0F) : 0.0F);
		float teamRowH = px(44.0F);
		float teamsExtra = 0.0F;

		for (Social.RelationList list : visibleTeams) {
			teamsExtra += inlineColorExtra("cp_list_" + list.id());
		}

		float teamsListBottom = visibleTeams.isEmpty() ? teamsListTop + px(20.0F) : teamsListTop + visibleTeams.size() * teamRowH + teamsExtra;
		float teamHelperPx = font(11.3F);
		float teamHelperY = teamsListBottom + px(10.0F);
		float teamsRow1H = teamHelperY + UiPainter.lineHeight(FontWeight.REGULAR, teamHelperPx) + px(15.0F) - y;

		// "Used by" chips wrap across the panel width.
		float teamChipPx = font(11.4F);
		float teamChipH = px(26.0F);
		float teamChipStartY = y + teamsRow1H + px(38.0F);
		float teamInnerW = contentW - px(32.0F);
		int teamChipRows = 1;
		float teamChipX = 0.0F;
		List<TeamChip> teamChips = new ArrayList<>();

		for (String moduleId : teamUsers) {
			Module owner = CoreLib.modules().find(moduleId).orElse(null);
			String ownerName = owner == null ? moduleId : owner.descriptor().name();
			boolean ownerOn = owner == null || CoreLib.modules().status(moduleId).enabled();
			String text = ownerOn ? ownerName : ownerName + "  ·  off";
			float cw = UiPainter.textWidth(FontWeight.MEDIUM, teamChipPx, text) + px(24.0F);
			teamChips.add(new TeamChip(text, ownerOn, cw));

			if (teamChipX > 0.0F && teamChipX + cw > teamInnerW) {
				teamChipRows++;
				teamChipX = 0.0F;
			}

			teamChipX += cw + px(8.0F);
		}

		float teamsRow2H = teamUsers.isEmpty() ? px(66.0F) : (teamChipStartY - (y + teamsRow1H)) + teamChipRows * teamChipH + (teamChipRows - 1) * px(6.0F) + px(16.0F);
		float teamsPanelH = teamsRow1H + teamsRow2H;

		// Panel background first, then the two rows.
		drawRowsPanel(y, teamsPanelH);
		drawAltStripe(contentX, y + teamsRow1H, contentW, teamsRow2H);
		UiPainter.rect(dl, contentX + px(14.0F), y + teamsRow1H, contentW - px(28.0F), px(1.0F), 0, pal.divider);

		// Teams row: label and round + / x button.
		UiPainter.text(dl, FontWeight.MEDIUM, teamLabelPx, contentX + px(16.0F), y + px(12.0F), pal.text, "Teams");
		float teamAddSize = px(32.0F);
		float teamAddX = contentX + contentW - px(16.0F) - teamAddSize;
		float teamAddY = y + px(12.0F) + (teamLabelLH - teamAddSize) * 0.5F;
		boolean overTeamAdd = mouseIn(teamAddX, teamAddY, teamAddSize, teamAddSize) && windowHovered;
		boolean teamAddClicked = hit("teams#add", teamAddX, teamAddY, teamAddSize, teamAddSize);

		if (teamAddClicked) {
			socialCreatingTeam = !socialCreatingTeam;

			if (socialCreatingTeam) {
				socialNewList.set("");
				socialFocusTeamInput = true;
			}
		}

		float teamAddCx = teamAddX + teamAddSize * 0.5F;
		float teamAddCy = teamAddY + teamAddSize * 0.5F;
		boolean teamAddActive = overTeamAdd || socialCreatingTeam;
		UiPainter.circle(dl, teamAddCx, teamAddCy, teamAddSize * 0.5F, teamAddActive ? UiPainter.withAlpha(pal.accent, 0.16F) : pal.pillFill, teamAddActive ? UiPainter.withAlpha(pal.accent, 0.50F) : pal.pillBorder, px(1.2F));
		Icons.draw(dl, socialCreatingTeam ? Icons.CLOSE : Icons.PLUS, teamAddCx, teamAddCy, px(15.0F), teamAddActive ? pal.accent : pal.textDim, px(1.8F));

		if (socialCreatingTeam) {
			float createY = y + px(42.0F);
			float createH = px(30.0F);
			float createInputX = contentX + px(16.0F);
			float createInputW = px(230.0F);
			float createBtnX = createInputX + createInputW + px(8.0F);

			if (socialFocusTeamInput) {
				ImGui.setKeyboardFocusHere();
				socialFocusTeamInput = false;
			}

			textInput("teams#new_name", createInputX, createY, createInputW, createH, socialNewList, "Team name...", font(11.8F), true);
			// Enter submits only while the name field itself was just active.
			boolean submitWithEnter = ImGui.isItemDeactivated() && (ImGui.isKeyPressed(ImGuiKey.Enter) || ImGui.isKeyPressed(ImGuiKey.KeypadEnter));

			if (btn("teams#create", createBtnX, createY, px(78.0F), createH, "Create", -1, BTN_SOFT, true) || submitWithEnter) {
				createTeam(social, lists, socialNewList.get());
			}
		}

		if (visibleTeams.isEmpty()) {
			String emptyTeams = teams.isEmpty() ? "No entries" : "No teams match \"" + search.get().trim() + "\"";
			UiPainter.text(dl, FontWeight.REGULAR, font(11.8F), contentX + px(16.0F), teamsListTop + px(1.0F), pal.textFaint, emptyTeams);
		} else {
			float teamSwatchW = px(30.0F);
			float teamSwatchH = px(20.0F);
			float teamRowY = teamsListTop;

			for (int ti = 0; ti < visibleTeams.size(); ti++) {
				Social.RelationList team = visibleTeams.get(ti);
				String teamEditorId = "cp_list_" + team.id();
				float teamExtra = inlineColorExtra(teamEditorId);
				boolean teamHovered = mouseIn(contentX, teamRowY, contentW, teamRowH) && windowHovered;

				if (teamHovered) {
					UiPainter.rect(dl, contentX + px(6.0F), teamRowY + px(2.0F), contentW - px(12.0F), teamRowH - px(4.0F), px(10.0F), pal.rowHover);
				}

				float teamRowCy = teamRowY + teamRowH * 0.5F;
				float teamSx = contentX + px(16.0F);
				float teamSy = teamRowCy - teamSwatchH * 0.5F;
				boolean teamSwRightClicked = listSwatch("lsw#list:" + team.id(), teamSx, teamSy, teamSwatchW, teamSwatchH, team.color());
				List<String> memberNames = membersByList.getOrDefault(team.id(), List.of());

				float teamTextX = teamSx + teamSwatchW + px(12.0F);
				float teamTextMax = contentX + contentW - teamTextX - px(56.0F);
				UiPainter.text(dl, FontWeight.MEDIUM, font(12.9F), teamTextX, teamRowY + px(6.0F), pal.text, UiPainter.trim(FontWeight.MEDIUM, font(12.9F), team.name(), teamTextMax));
				String teamSub;

				if (memberNames.isEmpty()) {
					teamSub = "No members yet";
				} else {
					int shownNames = Math.min(3, memberNames.size());
					teamSub = memberNames.size() + (memberNames.size() == 1 ? " member  ·  " : " members  ·  ") + String.join(", ", memberNames.subList(0, shownNames)) + (memberNames.size() > shownNames ? " +" + (memberNames.size() - shownNames) : "");
				}

				UiPainter.text(dl, FontWeight.REGULAR, font(11.1F), teamTextX, teamRowY + px(25.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.1F), teamSub, teamTextMax));

				if (iconBtn("ldel#list:" + team.id(), contentX + contentW - px(42.0F), teamRowCy - px(16.0F), px(32.0F), Icons.TRASH, pal.textFaint, px(15.0F), px(1.6F))) {
					if (colorEditorOpen(teamEditorId)) {
						closeColorEditor();
					}

					social.deleteList(team.id());
					CoreLib.notify(NotificationType.INFO, "Team deleted", memberNames.isEmpty() ? team.name() + " was removed." : team.name() + " was removed. Its people moved to Neutral.");
				} else {
					toggleColorEditor(teamEditorId, teamSwRightClicked, () -> new ColorEditor(teamEditorId, 2, null, null, team.id(), team.name() + " color"));
				}

				// The editor drops down inside the Teams panel and pushes the next team and the Used by row down.
				if (teamExtra > 0.0F && colorEditorOpen(teamEditorId)) {
					float teamRowBottom = teamRowY + teamRowH;
					UiPainter.rect(dl, contentX + px(14.0F), teamRowBottom, contentW - px(28.0F), px(1.0F), 0, pal.divider);
					float ew = inlineColorWidth(contentW - px(32.0F));
					drawInlineColorEditor(contentX + px(16.0F), teamRowBottom + px(INLINE_EDITOR_GAP + INLINE_EDITOR_PAD), ew);
				}

				teamRowY += teamRowH + teamExtra;
			}
		}

		UiPainter.text(dl, FontWeight.REGULAR, teamHelperPx, contentX + px(16.0F), teamHelperY, pal.textDim, "Teams are shared by every mod that uses them.");

		// Used by row
		float teamsUsedTop = y + teamsRow1H;
		UiPainter.text(dl, FontWeight.MEDIUM, teamLabelPx, contentX + px(16.0F), teamsUsedTop + px(12.0F), pal.text, "Used by");

		if (teamUsers.isEmpty()) {
			UiPainter.text(dl, FontWeight.REGULAR, font(11.8F), contentX + px(16.0F), teamsUsedTop + px(36.0F), pal.textFaint, "No mods are using teams yet");
		} else {
			float chipDrawX = contentX + px(16.0F);
			float chipDrawY = teamChipStartY;

			for (TeamChip teamChip : teamChips) {
				if (chipDrawX > contentX + px(16.0F) && chipDrawX + teamChip.width() > contentX + contentW - px(16.0F)) {
					chipDrawX = contentX + px(16.0F);
					chipDrawY += teamChipH + px(6.0F);
				}

				chip(chipDrawX, chipDrawY, teamChip.label(), teamChipPx, teamChip.enabled() ? pal.text : pal.textFaint, pal.pillFill, pal.pillBorder, px(12.0F), teamChipH);
				chipDrawX += teamChip.width() + px(8.0F);
			}
		}

		y += teamsPanelH + px(18.0F);

		y = drawSectionTitle("Add Player", y);
		float panelH = px(58.0F);
		drawRowsPanel(y, panelH);
		float cy = y + panelH * 0.5F;
		float rightX = contentX + contentW - px(16.0F);
		float fieldH = px(30.0F);
		float addW = px(78.0F);
		float listW = px(136.0F);
		float nameW = px(200.0F);
		float addX = rightX - addW;
		float listX = addX - px(8.0F) - listW;
		float nameX = listX - px(8.0F) - nameW;
		float addY = cy - fieldH * 0.5F;

		textInput("social#name", nameX, addY, nameW, fieldH, socialName, "Player name...", font(11.8F), true);
		// Enter submits only while the name field itself was just active.
		boolean nameSubmitted = ImGui.isItemDeactivated() && (ImGui.isKeyPressed(ImGuiKey.Enter) || ImGui.isKeyPressed(ImGuiKey.KeypadEnter));

		Social.RelationList selectedList = social.list(socialListId);
		boolean listOpen = dropdownPill("social#list_pill", listX, addY, listW, fieldH, selectedList == null ? "Friend" : selectedList.name(), true);
		List<String> listNames = new ArrayList<>();
		int listSel = 0;

		for (int i = 0; i < lists.size(); i++) {
			listNames.add(lists.get(i).name());

			if (lists.get(i).id().equals(socialListId)) {
				listSel = i;
			}
		}

		optionPopup("social_list", listOpen, listX, addY + fieldH + px(6.0F), listW, listNames, listSel, picked -> {
			if (picked >= 0 && picked < lists.size()) {
				socialListId = lists.get(picked).id();
			}
		});

		boolean addClicked = btn("social#add", addX, addY, addW, fieldH, socialAdding ? "Adding..." : "Add", -1, BTN_SOFT, !socialAdding);

		if ((addClicked || nameSubmitted) && !socialAdding) {
			String name = socialName.get().trim();

			if (name.isEmpty()) {
				CoreLib.notify(NotificationType.INFO, "Teams", "Type a player name first.");
			} else {
				socialAdding = true;
				String targetList = socialListId;
				social.addByName(name, targetList, entry -> {
					socialAdding = false;

					if (entry != null) {
						Social.RelationList list = social.list(entry.listId());
						CoreLib.notify(NotificationType.SUCCESS, "Added " + entry.name(), "List: " + (list == null ? entry.listId() : list.name()));
						socialName.set("");
					}
				});
			}
		}

		float labelMax = Math.max(px(80.0F), nameX - px(14.0F) - (contentX + px(16.0F)));
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), y + px(9.0F), pal.text, UiPainter.trim(FontWeight.MEDIUM, font(13.2F), "Add a player", labelMax));
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), y + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Resolves the name and adds the player to the selected team or list.", labelMax));
		y += panelH + px(16.0F);

		// Online players quick add
		List<String> online = new ArrayList<>();

		if (minecraft != null && minecraft.getConnection() != null) {
			for (PlayerInfo info : minecraft.getConnection().getOnlinePlayers()) {
				String playerName = info.getProfile().name();

				if (playerName != null && !playerName.isBlank() && !online.contains(playerName)) {
					online.add(playerName);
				}
			}
		}

		if (!online.isEmpty()) {
			float labelPx = font(11.5F);
			UiPainter.text(dl, FontWeight.MEDIUM, labelPx, contentX + px(2.0F), y, pal.textDim, "Online players  ·  click a name to add to " + (selectedList == null ? "Friend" : selectedList.name()));
			float chipH = px(26.0F);
			float chipPx = font(11.3F);
			float chipX = contentX;
			float chipRowY = y + px(21.0F);

			for (int i = 0; i < Math.min(online.size(), 18); i++) {
				String playerName = online.get(i);
				String text = "+ " + playerName;
				float cw = UiPainter.textWidth(FontWeight.MEDIUM, chipPx, text) + px(22.0F);

				if (chipX + cw > contentX + contentW && chipX > contentX) {
					chipX = contentX;
					chipRowY += chipH + px(6.0F);
				}

				boolean clicked = hit("social#online#" + i, chipX, chipRowY, cw, chipH);
				boolean hov = ImGui.isItemHovered();
				float chipR = chipH * 0.5F;
				UiPainter.rect(dl, chipX, chipRowY, cw, chipH, chipR, hov ? pal.pillHover : pal.pillFill);
				UiPainter.rectOutline(dl, chipX + px(0.6F), chipRowY + px(0.6F), cw - px(1.2F), chipH - px(1.2F), chipR, hov ? UiPainter.lighten(pal.pillBorder, 0.15F) : pal.pillBorder, px(1.1F));
				UiPainter.text(dl, FontWeight.MEDIUM, chipPx, chipX + px(11.0F), chipRowY + (chipH - UiPainter.lineHeight(FontWeight.MEDIUM, chipPx)) * 0.5F, hov ? pal.text : pal.textDim, text);

				if (clicked && !socialAdding) {
					socialAdding = true;
					String targetList = socialListId;
					social.addByName(playerName, targetList, entry -> {
						socialAdding = false;

						if (entry != null) {
							Social.RelationList list = social.list(entry.listId());
							CoreLib.notify(NotificationType.SUCCESS, "Added " + entry.name(), "List: " + (list == null ? entry.listId() : list.name()));
						}
					});
				}

				chipX += cw + px(8.0F);
			}

			y = chipRowY + chipH + px(18.0F);
		}

		// People (filtered by the header search)
		List<Social.Entry> entries = allEntries;
		List<Social.Entry> visibleEntries = new ArrayList<>();

		for (Social.Entry entry : entries) {
			Social.RelationList owner = social.list(entry.listId());

			if (matches(entry.name(), owner == null ? entry.listId() : owner.name(), entry.note())) {
				visibleEntries.add(entry);
			}
		}

		y = drawSectionTitle("People (" + visibleEntries.size() + ")", y);

		if (visibleEntries.isEmpty()) {
			String emptyPeople = entries.isEmpty() ? "No people yet. Add a player by name, or add someone who is online." : "No people match \"" + search.get().trim() + "\".";
			UiPainter.text(dl, FontWeight.REGULAR, font(12.2F), contentX + px(2.0F), y + px(4.0F), pal.textDim, emptyPeople);
			y += px(38.0F);
		} else {
			float rowH = px(50.0F);
			drawRowsPanel(y, visibleEntries.size() * rowH);
			float ry = y;
			int idx = 0;

			for (Social.Entry entry : visibleEntries) {
				if (idx % 2 == 1) {
					drawAltStripe(contentX, ry, contentW, rowH);
				}

				if (mouseIn(contentX, ry, contentW, rowH) && windowHovered) {
					drawHoverStripe(contentX, ry, contentW, rowH);
				}

				Social.RelationList list = social.list(entry.listId());
				int listColor = list == null ? pal.textDim : 0xFF000000 | list.color();
				float cyRow = ry + rowH * 0.5F;
				UiPainter.circle(dl, contentX + px(24.0F), cyRow, px(6.0F), listColor, UiPainter.withAlpha(0xFFFFFFFF, 0.35F), px(1.2F));
				UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(42.0F), ry + px(8.0F), pal.text, UiPainter.trim(FontWeight.MEDIUM, font(13.2F), entry.name(), contentW - px(280.0F)));
				String sub = (list == null ? entry.listId() : list.name()) + (entry.note() == null || entry.note().isBlank() ? "" : "  ·  " + entry.note());
				UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(42.0F), ry + px(28.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), sub, contentW - px(280.0F)));

				if (iconBtn("social#remove#" + entry.uuid(), contentX + contentW - px(42.0F), cyRow - px(16.0F), px(32.0F), Icons.TRASH, pal.textFaint, px(15.0F), px(1.6F))) {
					social.remove(entry.uuid());
					CoreLib.notify(NotificationType.INFO, "Removed " + entry.name(), "The person is no longer on any list.");
				}

				ry += rowH;
				idx++;
			}

			y += visibleEntries.size() * rowH + px(18.0F);
		}

		// Default lists (Friend, Enemy, Neutral): their colors stay editable here.
		List<Social.RelationList> builtinLists = new ArrayList<>();

		for (Social.RelationList list : lists) {
			if (list.builtin()) {
				builtinLists.add(list);
			}
		}

		y = drawSectionTitle("Default lists", y);
		float listRowH = px(48.0F);
		float listsExtra = 0.0F;

		for (Social.RelationList list : builtinLists) {
			listsExtra += inlineColorExtra("cp_list_" + list.id());
		}

		drawRowsPanel(y, builtinLists.size() * listRowH + listsExtra);
		float ly = y;
		int li = 0;

		for (Social.RelationList list : builtinLists) {
			String listEditorId = "cp_list_" + list.id();
			float listExtra = inlineColorExtra(listEditorId);

			if (li % 2 == 1) {
				drawAltStripe(contentX, ly, contentW, listRowH);
			}

			if (mouseIn(contentX, ly, contentW, listRowH) && windowHovered) {
				drawHoverStripe(contentX, ly, contentW, listRowH);
			}

			float cyRow = ly + listRowH * 0.5F;
			String key = "list:" + list.id();
			float sw = px(30.0F);
			float sh = px(20.0F);
			float sx = contentX + px(16.0F);
			float sy = cyRow - sh * 0.5F;
			boolean swRightClicked = listSwatch("lsw#" + key, sx, sy, sw, sh, list.color());
			UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(60.0F), ly + px(7.0F), pal.text, list.name());
			int listCount = membersByList.getOrDefault(list.id(), List.of()).size();

			String sub = "Built in  ·  " + listCount + (listCount == 1 ? " person" : " people");
			UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(60.0F), ly + px(26.0F), pal.textDim, sub);
			toggleColorEditor(listEditorId, swRightClicked, () -> new ColorEditor(listEditorId, 2, null, null, list.id(), list.name() + " color"));

			// The editor drops down inside the list panel and pushes the next list down.
			if (listExtra > 0.0F && colorEditorOpen(listEditorId)) {
				float listRowBottom = ly + listRowH;
				UiPainter.rect(dl, contentX + px(14.0F), listRowBottom, contentW - px(28.0F), px(1.0F), 0, pal.divider);
				float ew = inlineColorWidth(contentW - px(32.0F));
				drawInlineColorEditor(contentX + px(16.0F), listRowBottom + px(INLINE_EDITOR_GAP + INLINE_EDITOR_PAD), ew);
			}

			ly += listRowH + listExtra;
			li++;
		}

		y += builtinLists.size() * listRowH + listsExtra + px(18.0F);

		// Options
		y = drawSectionTitle("Options", y);
		float optH = px(50.0F);
		drawRowsPanel(y, optH * 2.0F);
		boolean lookup = social.networkLookupEnabled();

		if (mouseIn(contentX, y, contentW, optH) && windowHovered) {
			drawHoverStripe(contentX, y, contentW, optH);
		}

		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), y + px(7.0F), pal.text, "Mojang name lookups");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), y + px(26.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Resolve names online. When off, only players on your server can be added.", contentW - px(86.0F)));

		if (toggleControl("social#lookup", contentX + contentW - px(16.0F) - px(40.0F), y + (optH - px(22.0F)) * 0.5F, px(40.0F), px(22.0F), lookup, true)) {
			social.setNetworkLookupEnabled(!lookup);
		}

		float oy2 = y + optH;

		if (mouseIn(contentX, oy2, contentW, optH) && windowHovered) {
			drawHoverStripe(contentX, oy2, contentW, optH);
		}

		float btnW2 = px(82.0F);
		float btnH2 = px(30.0F);
		float impX = contentX + contentW - px(16.0F) - btnW2;
		float copX = impX - px(8.0F) - btnW2;

		if (btn("social#copy", copX, oy2 + (optH - btnH2) * 0.5F, btnW2, btnH2, "Copy", Icons.COPY, BTN_GHOST, true)) {
			GLFW.glfwSetClipboardString(minecraft.getWindow().handle(), social.exportText());
			CoreLib.notify(NotificationType.SUCCESS, "Teams copied", "Teams and people are on your clipboard.");
		}

		if (btn("social#import", impX, oy2 + (optH - btnH2) * 0.5F, btnW2, btnH2, "Import", -1, BTN_GHOST, true)) {
			String text = GLFW.glfwGetClipboardString(minecraft.getWindow().handle());

			if (text != null && social.importText(text)) {
				CoreLib.notify(NotificationType.SUCCESS, "Teams imported", "Teams and people from the clipboard were added.");
			} else {
				CoreLib.notify(NotificationType.WARNING, "Nothing to import", "Copy an export first, then press Import.");
			}
		}

		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), oy2 + px(7.0F), pal.text, "Copy or import");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), oy2 + px(26.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Share your whole social setup with one copy and paste.", contentW - px(220.0F)));
		y += optH * 2.0F + px(16.0F);
		setMaxScroll(y, top);
	}

	/** Creates a team (custom list) from the Social page + row. */
	private void createTeam(Social social, List<Social.RelationList> lists, String rawName) {
		String name = rawName == null ? "" : rawName.trim();

		if (name.isEmpty()) {
			CoreLib.notify(NotificationType.INFO, "Teams", "Type a name for the new team first.");
			return;
		}

		for (Social.RelationList list : lists) {
			if (list.name().equalsIgnoreCase(name)) {
				CoreLib.notify(NotificationType.WARNING, "Team not created", "A list or team named \"" + name + "\" already exists.");
				return;
			}
		}

		int[] colors = {0xFF3DB8B0, 0xFF9B7BFF, 0xFFFFA24A, 0xFFFF7FB0, 0xFF3D8BFF, 0xFF4CD98A};
		int customCount = 0;

		for (Social.RelationList list : lists) {
			if (!list.builtin()) {
				customCount++;
			}
		}

		Social.RelationList created = social.createList(name, colors[customCount % colors.length]);

		if (created != null) {
			socialListId = created.id();
			socialCreatingTeam = false;
			socialNewList.set("");
			search.set("");
			CoreLib.notify(NotificationType.SUCCESS, "Team created", name + " is ready. Add players to it below.");
		}
	}

	/** One "Used by" chip: label, module enabled state and full width. */
	private record TeamChip(String label, boolean enabled, float width) {
	}

	/** Draws a list colour swatch and returns true when it was right-clicked. */
	private boolean listSwatch(String id, float sx, float sy, float sw, float sh, int color) {
		boolean over = mouseIn(sx, sy, sw, sh) && windowHovered;
		boolean rightClicked = rightHit(id, sx, sy, sw, sh);

		if (over) {
			UiPainter.rectOutline(dl, sx - px(2.5F), sy - px(2.5F), sw + px(5.0F), sh + px(5.0F), px(9.0F), UiPainter.withAlpha(pal.accent, 0.45F), px(1.4F));
		}

		UiPainter.rect(dl, sx, sy, sw, sh, px(7.0F), pal.inputFill);
		UiPainter.rect(dl, sx + px(3.0F), sy + px(3.0F), sw - px(6.0F), sh - px(6.0F), px(4.5F), 0xFF000000 | color);
		UiPainter.rectOutline(dl, sx + px(0.6F), sy + px(0.6F), sw - px(1.2F), sh - px(1.2F), px(7.0F), pal.inputBorder, px(1.1F));
		return rightClicked;
	}

	// ------------------------------------------------------------------
	// Profiles page
	// ------------------------------------------------------------------

	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

	private static String formatDate(long millis) {
		try {
			return DATE_FORMAT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate());
		} catch (RuntimeException exception) {
			return "";
		}
	}

	private void renderProfilesPage(float top) {
		float y = top;
		Profiles profiles = CoreLib.profiles();
		Profiles.Profile current = profiles.current();
		float fieldH = px(30.0F);

		// Save current setup
		y = drawSectionTitle("Save Current Setup", y);
		float panelH = px(58.0F);
		drawRowsPanel(y, panelH);

		if (mouseIn(contentX, y, contentW, panelH) && windowHovered) {
			drawHoverStripe(contentX, y, contentW, panelH);
		}

		float cy = y + panelH * 0.5F;
		float rightX = contentX + contentW - px(16.0F);
		float saveW = px(112.0F);
		float fieldW = px(210.0F);
		float saveX = rightX - saveW;
		float inputX = saveX - px(8.0F) - fieldW;

		if (btn("profiles#save", saveX, cy - fieldH * 0.5F, saveW, fieldH, "Save Profile", -1, BTN_PRIMARY, true)) {
			String name = profileName.get().trim();

			if (name.isEmpty()) {
				CoreLib.notify(NotificationType.INFO, "Profiles", "Type a profile name first.");
			} else {
				Profiles.Profile saved = profiles.saveGlobal(name);
				profileName.set("");
				CoreLib.notify(NotificationType.SUCCESS, "Profile saved", "Captured every module state and setting in '" + saved.name() + "'.");
			}
		}

		textInput("profiles#name", inputX, cy - fieldH * 0.5F, fieldW, fieldH, profileName, "Profile name...", font(11.8F), true);
		float labelMax = Math.max(px(80.0F), inputX - px(12.0F) - (contentX + px(16.0F)));
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), y + px(9.0F), pal.text, "Save the current setup");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), y + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Captures which modules are enabled and the value of every setting.", labelMax));
		y += panelH + px(18.0F);

		// Global profiles
		List<Profiles.Profile> globals = profiles.global();
		y = drawSectionTitle("Global Profiles (" + globals.size() + ")", y);

		if (globals.isEmpty()) {
			UiPainter.text(dl, FontWeight.REGULAR, font(12.2F), contentX + px(2.0F), y + px(4.0F), pal.textDim, "No global profiles yet. Save one above to get started.");
			y += px(38.0F);
		} else {
			float rowH = px(50.0F);
			drawRowsPanel(y, globals.size() * rowH);
			float ry = y;
			int idx = 0;

			for (Profiles.Profile profile : globals) {
				if (idx % 2 == 1) {
					drawAltStripe(contentX, ry, contentW, rowH);
				}

				if (mouseIn(contentX, ry, contentW, rowH) && windowHovered) {
					drawHoverStripe(contentX, ry, contentW, rowH);
				}

				float cyRow = ry + rowH * 0.5F;
				float delW = px(68.0F);
				float expW = px(74.0F);
				float appW = px(62.0F);
				float bh = px(28.0F);
				float delX = contentX + contentW - px(16.0F) - delW;
				float expX = delX - px(6.0F) - expW;
				float appX = expX - px(6.0F) - appW;

				if (btn("prof#apply#" + idx, appX, cyRow - bh * 0.5F, appW, bh, "Apply", -1, BTN_SOFT, true)) {
					profiles.applyGlobal(profile.name());
					closeColorEditor();
				}

				if (btn("prof#export#" + idx, expX, cyRow - bh * 0.5F, expW, bh, "Export", -1, BTN_GHOST, true)) {
					String text = profiles.exportGlobal(profile.name());

					if (text != null) {
						GLFW.glfwSetClipboardString(minecraft.getWindow().handle(), text);
						Path target = Io.exportDir().resolve("profile-" + Io.safeFileName(profile.name()) + ".txt");
						Io.writeNow(target, text);
						CoreLib.notify(NotificationType.SUCCESS, "Profile exported", "Copied to clipboard and saved to config/corelib/exports.");
					} else {
						CoreLib.notify(NotificationType.WARNING, "Export failed", "Could not read the profile '" + profile.name() + "'.");
					}
				}

				if (btn("prof#delete#" + idx, delX, cyRow - bh * 0.5F, delW, bh, "Delete", -1, BTN_DANGER, true)) {
					profiles.deleteGlobal(profile.name());
					CoreLib.notify(NotificationType.INFO, "Profile deleted", profile.name() + " was removed.");
				}

				float nameX = contentX + px(16.0F);
				float namePx = font(13.2F);
				String shownName = UiPainter.trim(FontWeight.MEDIUM, namePx, profile.name(), Math.max(px(40.0F), appX - px(10.0F) - nameX));
				UiPainter.text(dl, FontWeight.MEDIUM, namePx, nameX, ry + px(8.0F), pal.text, shownName);
				boolean isCurrent = current != null && current.name().equals(profile.name());
				float subX = nameX;
				float subY = ry + px(29.0F);

				if (isCurrent) {
					float ch = px(18.0F);
					float chipY = ry + px(27.0F);
					subX += chip(nameX, chipY, "Current", font(10.0F), pal.accent, UiPainter.withAlpha(pal.accent, 0.15F), UiPainter.withAlpha(pal.accent, 0.28F), px(8.0F), ch) + px(8.0F);
					subY = chipY + (ch - UiPainter.lineHeight(FontWeight.REGULAR, font(11.3F))) * 0.5F;
				}

				UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), subX, subY, pal.textDim, formatDate(profile.createdAt()));
				ry += rowH;
				idx++;
			}

			y += globals.size() * rowH + px(18.0F);
		}

		// Import from clipboard
		float impH = px(58.0F);
		drawRowsPanel(y, impH);

		if (mouseIn(contentX, y, contentW, impH) && windowHovered) {
			drawHoverStripe(contentX, y, contentW, impH);
		}

		float icy = y + impH * 0.5F;
		float impW = px(98.0F);

		if (btn("profiles#import", rightX - impW, icy - fieldH * 0.5F, impW, fieldH, "Import", Icons.FILE, BTN_GHOST, true)) {
			String text = GLFW.glfwGetClipboardString(minecraft.getWindow().handle());
			Profiles.Profile imported = text == null || text.isBlank() ? null : profiles.importText(text);
			boolean fromFile = false;

			if (imported == null) {
				// Clipboard empty or not a profile: try the newest exported profile file.
				imported = importFromExports(profiles);
				fromFile = imported != null;
			}

			if (imported != null) {
				CoreLib.notify(NotificationType.SUCCESS, "Profile imported", "'" + imported.name() + "' is ready in your global profiles" + (fromFile ? " (from the exports folder)." : "."));
			} else {
				CoreLib.notify(NotificationType.WARNING, "Nothing to import", "Copy an exported profile, or export one first so it is saved in config/corelib/exports.");
			}
		}

		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), y + px(9.0F), pal.text, "Import a profile");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), y + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Uses a copied export on the clipboard first, then the newest file in config/corelib/exports.", contentW - px(150.0F)));
		y += impH + px(18.0F);

		// Module profiles
		y = drawSectionTitle("Module Profiles", y);
		List<Module> modules = CoreLib.modules().all();

		if (!CoreLib.modules().isRegistered(profileModuleId)) {
			profileModuleId = modules.isEmpty() ? "" : modules.get(0).descriptor().id();
		}

		float modRowH = px(54.0F);
		drawRowsPanel(y, modRowH);
		float mcy = y + modRowH * 0.5F;
		float modPillW = px(190.0F);
		float modPillH = px(30.0F);
		float modPillX = rightX - modPillW;
		boolean hasMod = !profileModuleId.isEmpty() && CoreLib.modules().isRegistered(profileModuleId);
		String modName = CoreLib.modules().find(profileModuleId).map(module -> module.descriptor().name()).orElse("No modules");
		boolean modOpen = dropdownPill("prof#mod_pill", modPillX, mcy - modPillH * 0.5F, modPillW, modPillH, modName, !modules.isEmpty());
		List<String> modNames = new ArrayList<>();
		int modSel = 0;

		for (int i = 0; i < modules.size(); i++) {
			modNames.add(modules.get(i).descriptor().name());

			if (modules.get(i).id().equals(profileModuleId)) {
				modSel = i;
			}
		}

		optionPopup("prof_mod", modOpen, modPillX, mcy + modPillH * 0.5F + px(6.0F), modPillW, modNames, modSel, picked -> {
			if (picked >= 0 && picked < modules.size()) {
				profileModuleId = modules.get(picked).id();
				moduleProfileName.set("");
			}
		});

		float modLabelMax = Math.max(px(80.0F), modPillX - px(12.0F) - (contentX + px(16.0F)));
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), y + px(9.0F), pal.text, UiPainter.trim(FontWeight.MEDIUM, font(13.2F), "Module", modLabelMax));
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), y + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Pick the module whose profiles you want to manage.", modLabelMax));
		y += modRowH + px(10.0F);

		float mSaveH = px(54.0F);
		drawRowsPanel(y, mSaveH);
		float mscy = y + mSaveH * 0.5F;
		float mSaveW = px(92.0F);
		float mFieldW = px(190.0F);
		float mSaveX = rightX - mSaveW;
		float mInputX = mSaveX - px(8.0F) - mFieldW;

		if (btn("prof#save_mod", mSaveX, mscy - fieldH * 0.5F, mSaveW, fieldH, "Save", -1, BTN_PRIMARY, hasMod)) {
			String name = moduleProfileName.get().trim();

			if (name.isEmpty()) {
				CoreLib.notify(NotificationType.INFO, "Profiles", "Type a module profile name first.");
			} else {
				Profiles.Profile saved = profiles.saveModule(profileModuleId, name);
				moduleProfileName.set("");
				CoreLib.notify(NotificationType.SUCCESS, "Module profile saved", "Saved '" + saved.name() + "' for " + modName + ".");
			}
		}

		textInput("prof#mod_name", mInputX, mscy - fieldH * 0.5F, mFieldW, fieldH, moduleProfileName, "Profile name...", font(11.8F), hasMod);
		float mLabelMax = Math.max(px(80.0F), mInputX - px(12.0F) - (contentX + px(16.0F)));
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), y + px(9.0F), pal.text, "Save a module profile");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), y + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Stores only this module's settings.", mLabelMax));
		y += mSaveH + px(14.0F);

		if (hasMod) {
			List<Profiles.Profile> modProfiles = profiles.module(profileModuleId);

			if (modProfiles.isEmpty()) {
				UiPainter.text(dl, FontWeight.REGULAR, font(12.0F), contentX + px(2.0F), y + px(2.0F), pal.textDim, "No module profiles for " + modName + " yet.");
				y += px(36.0F);
			} else {
				float rowH = px(46.0F);
				drawRowsPanel(y, modProfiles.size() * rowH);
				float mry = y;
				int idx = 0;

				for (Profiles.Profile profile : modProfiles) {
					if (idx % 2 == 1) {
						drawAltStripe(contentX, mry, contentW, rowH);
					}

					if (mouseIn(contentX, mry, contentW, rowH) && windowHovered) {
						drawHoverStripe(contentX, mry, contentW, rowH);
					}

					float cyRow = mry + rowH * 0.5F;
					float delW = px(68.0F);
					float appW = px(62.0F);
					float bh = px(28.0F);
					float delX = contentX + contentW - px(16.0F) - delW;
					float appX = delX - px(6.0F) - appW;

					if (btn("prof#mapply#" + idx, appX, cyRow - bh * 0.5F, appW, bh, "Apply", -1, BTN_SOFT, true)) {
						profiles.applyModule(profileModuleId, profile.name());
						closeColorEditor();
					}

					if (btn("prof#mdelete#" + idx, delX, cyRow - bh * 0.5F, delW, bh, "Delete", -1, BTN_DANGER, true)) {
						profiles.deleteModule(profileModuleId, profile.name());
						CoreLib.notify(NotificationType.INFO, "Module profile deleted", profile.name() + " was removed.");
					}

					float namePx = font(13.2F);
					UiPainter.text(dl, FontWeight.MEDIUM, namePx, contentX + px(16.0F), cyRow - UiPainter.lineHeight(FontWeight.MEDIUM, namePx) * 0.5F, pal.text, UiPainter.trim(FontWeight.MEDIUM, namePx, profile.name(), Math.max(px(40.0F), appX - px(110.0F) - (contentX + px(16.0F)))));
					float datePx = font(11.0F);
					UiPainter.textRight(dl, FontWeight.REGULAR, datePx, appX - px(10.0F), cyRow - UiPainter.lineHeight(FontWeight.REGULAR, datePx) * 0.5F, pal.textFaint, formatDate(profile.createdAt()));
					mry += rowH;
					idx++;
				}

				y += modProfiles.size() * rowH + px(14.0F);
			}
		}

		// Info footer
		float footH = px(66.0F);
		float footRadius = px(14.0F);
		UiPainter.rect(dl, contentX, y, contentW, footH, footRadius, UiPainter.withAlpha(pal.accent, 0.08F));
		UiPainter.rectOutline(dl, contentX + px(0.6F), y + px(0.6F), contentW - px(1.2F), footH - px(1.2F), footRadius, UiPainter.withAlpha(pal.accent, 0.22F), px(1.1F));
		Icons.draw(dl, Icons.INFO, contentX + px(28.0F), y + footH * 0.5F, px(18.0F), pal.accent, px(1.7F));
		UiPainter.text(dl, FontWeight.REGULAR, font(11.8F), contentX + px(50.0F), y + px(13.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.8F), "Global profiles save every module state and setting. Module profiles save one module's settings.", contentW - px(70.0F)));
		UiPainter.text(dl, FontWeight.REGULAR, font(11.8F), contentX + px(50.0F), y + px(35.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.8F), "Exports are copied to the clipboard and saved in config/corelib/exports.", contentW - px(70.0F)));
		y += footH + px(10.0F);
		setMaxScroll(y, top);
	}

	/** Imports the newest exported profile file that parses cleanly; used when the clipboard holds no profile. */
	@Nullable
	private Profiles.Profile importFromExports(Profiles profiles) {
		Path dir = Io.exportDir();

		if (!Files.isDirectory(dir)) {
			return null;
		}

		List<Path> files;

		try (Stream<Path> stream = Files.list(dir)) {
			files = stream.filter(Files::isRegularFile).filter(path -> {
				String name = path.getFileName().toString();
				return name.startsWith("profile-") && name.endsWith(".txt");
			}).sorted(Comparator.comparingLong(Io::modifiedAt).reversed()).toList();
		} catch (IOException exception) {
			LOGGER.warn("Could not list profile exports: {}", exception.getMessage());
			return null;
		}

		for (Path file : files) {
			try {
				Profiles.Profile imported = profiles.importText(Files.readString(file, StandardCharsets.UTF_8));

				if (imported != null) {
					return imported;
				}
			} catch (IOException exception) {
				// Try the next export file.
			}
		}

		return null;
	}

	private void renderAppearancePage(float top) {
		float y = top;
		Theme current = theme;
		float rightX = contentX + contentW - px(16.0F);
		float rowH = px(54.0F);

		// General
		y = drawSectionTitle("General", y);
		float accExtra = inlineColorExtra(ACCENT_EDITOR_ID);
		float generalH = rowH * 7.0F + accExtra;
		drawRowsPanel(y, generalH);
		float ry = y;
		int alt = 0;

		// Accent color
		if (mouseIn(contentX, ry, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, ry, contentW, rowH);
		}

		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), ry + px(9.0F), pal.text, "Accent Color");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), ry + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Used for toggles, sliders, links and highlights.", contentW - px(130.0F)));
		float cyA = ry + rowH * 0.5F;
		float sw = px(58.0F);
		float sh = px(26.0F);
		float sx = rightX - sw;
		float sy = cyA - sh * 0.5F;
		float hexPx = font(10.8F);
		UiPainter.textRight(dl, FontWeight.MEDIUM, hexPx, sx - px(9.0F), cyA - UiPainter.lineHeight(FontWeight.MEDIUM, hexPx) * 0.5F, pal.textDim, String.format("#%06X", current.accent() & 0xFFFFFF));
		boolean overSwA = mouseIn(sx, sy, sw, sh) && windowHovered;
		boolean accRightClicked = rightHit("app#accent", sx, sy, sw, sh);

		if (overSwA) {
			UiPainter.rectOutline(dl, sx - px(2.5F), sy - px(2.5F), sw + px(5.0F), sh + px(5.0F), px(11.0F), UiPainter.withAlpha(pal.accent, 0.45F), px(1.4F));
		}

		drawColorSwatch(sx, sy, sw, sh, 0xFF000000 | current.accent(), Config.Animation.STATIC, current.accent());
		float accRowBottom = ry + rowH;
		toggleColorEditor(ACCENT_EDITOR_ID, accRightClicked, () -> new ColorEditor(ACCENT_EDITOR_ID, 1, null, null, null, "Accent Color"));

		// The accent editor drops down inside the General panel and pushes the rows below it down.
		if (accExtra > 0.0F && colorEditorOpen(ACCENT_EDITOR_ID)) {
			UiPainter.rect(dl, contentX + px(14.0F), accRowBottom, contentW - px(28.0F), px(1.0F), 0, pal.divider);
			float ew = inlineColorWidth(contentW - px(52.0F));
			drawInlineColorEditor(rightX - ew, accRowBottom + px(INLINE_EDITOR_GAP + INLINE_EDITOR_PAD), ew);
		}

		ry = accRowBottom + accExtra;
		alt++;

		// Color theme
		if (alt % 2 == 1) {
			drawAltStripe(contentX, ry, contentW, rowH);
		}

		if (mouseIn(contentX, ry, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, ry, contentW, rowH);
		}

		float cyS = ry + rowH * 0.5F;
		float styleW = px(170.0F);
		float styleH = px(30.0F);
		boolean styleOpen = dropdownPill("app#style", rightX - styleW, cyS - styleH * 0.5F, styleW, styleH, current.name(), true);
		List<Theme> presets = CoreLib.themes().presets();
		List<String> presetNames = new ArrayList<>();
		int presetSel = 0;

		for (int i = 0; i < presets.size(); i++) {
			presetNames.add(presets.get(i).name());

			if (presets.get(i).id().equals(current.id())) {
				presetSel = i;
			}
		}

					optionPopup("app_style", styleOpen, rightX - px(184.0F), cyS + px(15.0F) + px(6.0F), px(184.0F), presetNames, presetSel, picked -> {
			if (picked >= 0 && picked < presets.size()) {
				CoreLib.themes().applyPreset(presets.get(picked).id());
				// A preset can change the accent, so an open accent editor would be stale.
				closeColorEditor();
			}
		});

		float styleLabelMax = Math.max(px(80.0F), contentW - px(32.0F) - styleW - px(14.0F));
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), ry + px(9.0F), pal.text, "Color Theme");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), ry + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Palette preset. Applies its colors, corner radius and animation speed.", styleLabelMax));
		ry += rowH;
		alt++;

		// Glass finish
		if (alt % 2 == 1) {
			drawAltStripe(contentX, ry, contentW, rowH);
		}

		if (mouseIn(contentX, ry, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, ry, contentW, rowH);
		}

		float cyG = ry + rowH * 0.5F;
		GlassStyle glassStyle = CoreLib.themes().glass();
		float glassW = px(170.0F);
		float glassH = px(30.0F);
		boolean glassOpen = dropdownPill("app#glass", rightX - glassW, cyG - glassH * 0.5F, glassW, glassH, glassStyle.label(), true);
		GlassStyle[] glassStyles = GlassStyle.values();
		List<String> glassNames = new ArrayList<>();
		int glassSel = 0;

		for (int i = 0; i < glassStyles.length; i++) {
			glassNames.add(glassStyles[i].label());

			if (glassStyles[i] == glassStyle) {
				glassSel = i;
			}
		}

		optionPopup("app_glass", glassOpen, rightX - px(184.0F), cyG + px(15.0F) + px(6.0F), px(184.0F), glassNames, glassSel, picked -> {
			if (picked >= 0 && picked < glassStyles.length) {
				CoreLib.themes().setGlassStyle(glassStyles[picked]);
			}
		});

		float glassLabelMax = Math.max(px(80.0F), contentW - px(32.0F) - glassW - px(14.0F));
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), ry + px(9.0F), pal.text, "Glass Style");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), ry + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Light, dark, gray or white frosted glass for every panel.", glassLabelMax));
		ry += rowH;
		alt++;
		drawPreferenceSlider("ui_scale", ry, rowH, alt, "UI Scale", "Size of panels, spacing and icons.", current.uiScale() * 100.0F, 75.0F, 125.0F, 5.0F, 0, "%", value -> CoreLib.themes().setUiScale((float) (value / 100.0D)));
		ry += rowH;
		alt++;
		drawPreferenceSlider("font_scale", ry, rowH, alt, "Font Scale", "Size of all text. Layout stays the same.", current.fontScale() * 100.0F, 75.0F, 125.0F, 5.0F, 0, "%", value -> CoreLib.themes().setFontScale((float) (value / 100.0D)));
		ry += rowH;
		alt++;
		drawPreferenceSlider("radius", ry, rowH, alt, "Corner Radius", "Roundness of the window corners. Cards and tiles follow it.", current.cornerRadius(), 0.0F, 24.0F, 1.0F, 0, "px", value -> CoreLib.themes().setCornerRadius((float) value));
		ry += rowH;
		alt++;
		drawPreferenceSlider("anim_speed", ry, rowH, alt, "Animation Speed", "How fast menus scroll and popups open.", current.animationSpeed() * 100.0F, 25.0F, 250.0F, 5.0F, 0, "%", value -> CoreLib.themes().setAnimationSpeed((float) (value / 100.0D)));
		y += generalH + px(18.0F);

		// Tools
		y = drawSectionTitle("Tools", y);
		float toolH = rowH * 5.0F;
		drawRowsPanel(y, toolH);
		ry = y;
		alt = 0;
		drawActionRow("app#hud", ry, rowH, alt++, "HUD", "Open the HUD page for every widget setting and the drag editor.", "Open HUD", Icons.MONITOR, BTN_SOFT, true, () -> go(Tab.HUD, null));
		ry += rowH;
		drawActionRow("app#reload", ry, rowH, alt++, "Reload Resources", "Re-applies resource pack changes and clears reload badges.", "Reload", Icons.HISTORY, BTN_GHOST, true, () -> {
			CoreLibImpl impl = CoreLibImpl.get();

			if (impl != null) {
				impl.reloadResources();
			}
		});
		ry += rowH;
		drawActionRow("app#export", ry, rowH, alt++, "Export Settings", "Copies every module config to the clipboard and saves all-settings.json.", "Export", Icons.COPY, BTN_GHOST, true, this::exportAllSettings);
		ry += rowH;
		drawActionRow("app#import", ry, rowH, alt++, "Import Settings", "Applies exported settings from the clipboard.", "Import", Icons.FILE, BTN_GHOST, true, this::importAllSettings);
		ry += rowH;
		drawActionRow("app#reset_all", ry, rowH, alt++, "Reset Everything", "Restores every module setting, theme option and notification default.", resetAllArmed ? "Confirm Reset" : "Reset All", Icons.RESET, BTN_DANGER, true, this::resetEverything);
		y += toolH + px(10.0F);
		setMaxScroll(y, top);
	}

	private void renderSettingsPage(float top) {
		float y = top;
		float rowH = px(54.0F);
		float row2 = px(42.0F);
		float rightX = contentX + contentW - px(16.0F);

		// GUI keybind
		y = drawSectionTitle("GUI Keybind", y);
		Keybind menuBind = CoreLib.keybinds().find("corelib", "open_menu").orElse(null);

		if (menuBind == null) {
			UiPainter.text(dl, FontWeight.REGULAR, font(12.2F), contentX + px(2.0F), y + px(4.0F), pal.textDim, "The menu keybind is not registered.");
			y += px(38.0F);
		} else {
			float bindH = bindRowHeight(menuBind);
			drawRowsPanel(y, bindH);
			drawBindRow(menuBind, contentX, y, contentW, bindH, 0);
			y += bindH + px(18.0F);
		}

		// Notifications
		y = drawSectionTitle("Notifications", y);
		float notifH = rowH * 3.0F + row2;
		drawRowsPanel(y, notifH);
		float ry = y;
		int alt = 0;
		boolean enabled = CoreLib.notifier().enabled();

		if (mouseIn(contentX, ry, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, ry, contentW, rowH);
		}

		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), ry + px(9.0F), pal.text, "Enable Notifications");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), ry + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Show toast notifications for changes, profiles and errors.", contentW - px(86.0F)));

		if (toggleControl("settings#notifications", rightX - px(40.0F), ry + (rowH - px(22.0F)) * 0.5F, px(40.0F), px(22.0F), enabled, true)) {
			boolean next = !enabled;
			CoreLib.notifier().setEnabled(next);

			if (next) {
				CoreLib.notify(NotificationType.SUCCESS, "Notifications enabled", "Toasts will appear again.");
			}
		}

		ry += rowH;
		alt++;

		// Corner
		if (alt % 2 == 1) {
			drawAltStripe(contentX, ry, contentW, rowH);
		}

		if (mouseIn(contentX, ry, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, ry, contentW, rowH);
		}

		float cyC = ry + rowH * 0.5F;
		Notifier.Position[] positions = Notifier.Position.values();
		Notifier.Position position = CoreLib.notifier().position();
		float posW = px(170.0F);
		float posH = px(30.0F);
		boolean posOpen = dropdownPill("settings#corner", rightX - posW, cyC - posH * 0.5F, posW, posH, prettyPosition(position), true);
		List<String> posNames = new ArrayList<>();
		int posSel = 0;

		for (int i = 0; i < positions.length; i++) {
			posNames.add(prettyPosition(positions[i]));

			if (positions[i] == position) {
				posSel = i;
			}
		}

		optionPopup("settings_corner", posOpen, rightX - px(184.0F), cyC + px(15.0F) + px(6.0F), px(184.0F), posNames, posSel, picked -> {
			if (picked >= 0 && picked < positions.length) {
				CoreLib.notifier().setPosition(positions[picked]);

				if (positions[picked] != position && CoreLib.notifier().enabled()) {
					CoreLib.notify(NotificationType.INFO, "Notifications moved", "New toasts will slide in from the " + posNames.get(picked) + ".");
				}
			}
		});

		float posLabelMax = Math.max(px(80.0F), contentW - px(32.0F) - posW - px(14.0F));
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), ry + px(9.0F), pal.text, "Corner");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), ry + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Which corner notifications slide in from and stack in.", posLabelMax));
		ry += rowH;
		alt++;
		drawPreferenceSlider("notif_time", ry, rowH, alt, "Time on Screen", "How long each notification stays before it fades out.", CoreLib.notifier().defaultDuration() / 1000.0F, 1.0F, 15.0F, 1.0F, 0, "s", value -> CoreLib.notifier().setDefaultDuration((int) Math.round(value * 1000.0D)));
		ry += rowH;
		alt++;

		if (alt % 2 == 1) {
			drawAltStripe(contentX, ry, contentW, row2);
		}

		if (mouseIn(contentX, ry, contentW, row2) && windowHovered) {
			drawHoverStripe(contentX, ry, contentW, row2);
		}

		float showPx = font(13.2F);
		UiPainter.text(dl, FontWeight.MEDIUM, showPx, contentX + px(16.0F), ry + (row2 - UiPainter.lineHeight(FontWeight.MEDIUM, showPx)) * 0.5F, pal.text, "Test Notification");
		float testW = px(118.0F);
		float testH = px(28.0F);

		if (btn("settings#test_toast", rightX - testW, ry + (row2 - testH) * 0.5F, testW, testH, "Show Toast", -1, BTN_SOFT, enabled)) {
			CoreLib.notify(NotificationType.INFO, "Test notification", "This is how Core Lib notifications look.");
		}

		y += notifH + px(10.0F);
		setMaxScroll(y, top);
	}

	private static String prettyPosition(Notifier.Position position) {
		return switch (position) {
			case TOP_LEFT -> "Top Left";
			case TOP_RIGHT -> "Top Right";
			case BOTTOM_LEFT -> "Bottom Left";
			case BOTTOM_RIGHT -> "Bottom Right";
		};
	}

	private void drawPreferenceSlider(String id, float rowY, float rowH, int alt, String label, String desc, float value, float min, float max, float step, int decimals, String suffix, DoubleConsumer setter) {
		if (alt % 2 == 1) {
			drawAltStripe(contentX, rowY, contentW, rowH);
		}

		if (mouseIn(contentX, rowY, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, rowY, contentW, rowH);
		}

		float rightX = contentX + contentW - px(16.0F);
		float cy = rowY + rowH * 0.5F;
		float totalW = Math.min(px(286.0F), Math.max(px(170.0F), contentW * 0.42F));
		float boxW = px(58.0F);
		float gap = px(10.0F);
		float trackW = totalW - boxW - gap;
		float x = rightX - totalW;
		boolean hasDesc = desc != null && !desc.isBlank();
		float labelPx = font(13.2F);
		float descPx = font(11.3F);
		float labelY = hasDesc ? rowY + px(9.0F) : cy - UiPainter.lineHeight(FontWeight.MEDIUM, labelPx) * 0.5F;
		float reserve = totalW + px(14.0F);
		UiPainter.text(dl, FontWeight.MEDIUM, labelPx, contentX + px(16.0F), labelY, pal.text, UiPainter.trim(FontWeight.MEDIUM, labelPx, label, contentW - px(32.0F) - reserve));

		if (hasDesc) {
			UiPainter.text(dl, FontWeight.REGULAR, descPx, contentX + px(16.0F), rowY + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, descPx, desc, contentW - px(32.0F) - reserve + px(8.0F)));
		}

		float trackH = px(6.0F);
		boolean clicked = hit("pref#" + id, x - px(6.0F), cy - px(14.0F), trackW + px(12.0F), px(28.0F));
		boolean active = ImGui.isItemActive();
		boolean hovered = ImGui.isItemHovered();

		if (active || clicked) {
			float nt = UiPainter.clamp((mouseX - x) / trackW);
			float raw = min + nt * (max - min);

			if (step > 0.0F) {
				raw = min + Math.round((raw - min) / step) * step;
			}

			raw = Math.max(min, Math.min(max, raw));
			setter.accept(raw);
			value = raw;
		}

		float t = UiPainter.clamp((value - min) / Math.max(0.0001F, max - min));
		drawSliderTrack(x, cy, trackW, trackH, t, hovered, active);
		String boxText = String.format(Locale.ROOT, "%." + decimals + "f", value) + (suffix == null ? "" : suffix);
		drawSliderValueBox(rightX, cy, boxW, boxText);
	}

	private void drawActionRow(String id, float rowY, float rowH, int alt, String title, String desc, String buttonLabel, int iconId, int kind, boolean enabled, Runnable action) {
		if (alt % 2 == 1) {
			drawAltStripe(contentX, rowY, contentW, rowH);
		}

		if (mouseIn(contentX, rowY, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, rowY, contentW, rowH);
		}

		float rightX = contentX + contentW - px(16.0F);
		float cy = rowY + rowH * 0.5F;
		float bh = px(30.0F);
		float bw = Math.max(px(104.0F), UiPainter.textWidth(FontWeight.MEDIUM, font(12.3F), buttonLabel) + (iconId > 0 ? px(48.0F) : px(30.0F)));
		float reserve = bw + px(26.0F);
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), rowY + px(9.0F), pal.text, UiPainter.trim(FontWeight.MEDIUM, font(13.2F), title, contentW - px(32.0F) - reserve));
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), rowY + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), desc, contentW - px(32.0F) - reserve + px(8.0F)));

		if (btn("act#" + id, rightX - bw, cy - bh * 0.5F, bw, bh, buttonLabel, iconId, kind, enabled)) {
			action.run();
		}
	}

	private void exportAllSettings() {
		String text = CoreLib.configs().exportAll();
		GLFW.glfwSetClipboardString(minecraft.getWindow().handle(), text);
		Path target = Io.exportDir().resolve("all-settings.json");
		Io.executor().execute(() -> Io.writeNow(target, text));
		CoreLib.notify(NotificationType.SUCCESS, "Settings exported", "Copied to clipboard and saved to config/corelib/exports/all-settings.json.");
	}

	private void importAllSettings() {
		String text = GLFW.glfwGetClipboardString(minecraft.getWindow().handle());

		if (text == null || text.isBlank()) {
			CoreLib.notify(NotificationType.WARNING, "Nothing to import", "Copy exported settings first, then press Import.");
			return;
		}

		int count = 0;

		try {
			JsonElement rootElement = JsonParser.parseString(text);

			if (rootElement.isJsonObject()) {
				JsonObject root = rootElement.getAsJsonObject();

				for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
					String key = entry.getKey();

					if (key.equals("schema") || key.equals("type") || !entry.getValue().isJsonObject()) {
						continue;
					}

					Config config = CoreLib.configs().get(key);

					if (config != null) {
						config.importJson(entry.getValue().toString(), false);
						count++;
					}
				}
			}
		} catch (RuntimeException ignored) {
		}

		if (count > 0) {
			closeColorEditor();
			CoreLib.notify(NotificationType.SUCCESS, "Settings imported", "Applied the clipboard settings to " + count + (count == 1 ? " module." : " modules."));
		} else {
			CoreLib.notify(NotificationType.WARNING, "Could not import", "The clipboard does not contain Core Lib settings.");
		}
	}

	private void resetEverything() {
		if (!resetAllArmed) {
			resetAllArmed = true;
			CoreLib.notify(NotificationType.WARNING, "Reset everything?", "Press Confirm Reset to restore all modules and appearance settings.");
			return;
		}

		resetAllArmed = false;
		closeColorEditor();
		CoreLib.configs().resetAll();
		CoreLib.themes().applyPreset("midnight");
		CoreLib.themes().setGlassStyle(GlassStyle.DARK);
		CoreLib.themes().setCornerRadius(18.0F);
		CoreLib.themes().setUiScale(1.0F);
		CoreLib.themes().setFontScale(1.0F);
		CoreLib.themes().setAnimationSpeed(1.0F);
		CoreLib.notifier().setEnabled(true);
		CoreLib.notifier().setPosition(Notifier.Position.TOP_RIGHT);
		CoreLib.notifier().setDefaultDuration(3600);
		CoreLib.notify(NotificationType.SUCCESS, "Everything reset", "All module settings, appearance options and notification settings are back to their defaults.");
	}

	// ------------------------------------------------------------------
	// Changelog page
	// ------------------------------------------------------------------

	private record ChangelogItem(ChangelogManager.Entry entry, int projectOrder, int entryOrder) {
	}

	private void renderChangelogPage(float top) {
		ChangelogManager.ensureFresh();
		ChangelogManager.Snapshot snapshot = ChangelogManager.snapshot();
		float y = top + px(8.0F);
		float cardW = Math.max(px(120.0F), contentW - px(4.0F));

		if (snapshot.links().isEmpty() && snapshot.configErrors().isEmpty()) {
			y = drawChangelogEmpty(y, cardW, "No Modrinth pages linked yet", "Add Modrinth project links to config/corelib/changelog.json. Their updates will show here.");
			setMaxScroll(y, top);
			return;
		}

		for (String error : snapshot.configErrors()) {
			y = drawChangelogNotice(y, cardW, "Changelog links", error, pal.warning) + px(10.0F);
		}

		List<ChangelogItem> items = new ArrayList<>();
		List<ChangelogManager.Project> projects = snapshot.projects();
		boolean projectError = false;

		for (int p = 0; p < projects.size(); p++) {
			ChangelogManager.Project project = projects.get(p);

			if (project.error() != null && !project.error().isBlank()) {
				projectError = true;
				y = drawChangelogNotice(y, cardW, "Modrinth page", project.error(), pal.warning) + px(10.0F);
			}

			List<ChangelogManager.Entry> entries = project.entries();

			for (int e = 0; e < entries.size(); e++) {
				items.add(new ChangelogItem(entries.get(e), p, e));
			}
		}

		items.sort((a, b) -> {
			int byDate = Long.compare(b.entry().publishedAt(), a.entry().publishedAt());

			if (byDate != 0) {
				return byDate;
			}

			int byProject = Integer.compare(a.projectOrder(), b.projectOrder());
			return byProject != 0 ? byProject : Integer.compare(a.entryOrder(), b.entryOrder());
		});

		if (items.isEmpty()) {
			if (snapshot.loading()) {
				y = drawChangelogNotice(y, cardW, "Loading updates from Modrinth", "Fetching " + snapshot.links().size() + (snapshot.links().size() == 1 ? " linked page..." : " linked pages..."), pal.accent);
			} else if (snapshot.configErrors().isEmpty() && !projectError) {
				y = drawChangelogEmpty(y, cardW, "No updates found", "The linked Modrinth pages have no versions to show yet.");
			}

			setMaxScroll(y, top);
			return;
		}

		List<ChangelogManager.Entry> visible = new ArrayList<>();

		for (ChangelogItem item : items) {
			ChangelogManager.Entry entry = item.entry();
			StringBuilder body = new StringBuilder();

			for (ChangelogManager.Line line : entry.lines()) {
				if (body.length() > 0) {
					body.append(' ');
				}

				body.append(line.text());
			}

			if (matches(entry.projectTitle(), entry.projectSlug(), entry.versionNumber(), entry.name(), entry.type(), entry.date(), entry.minecraft(), entry.loaders(), body.toString())) {
				visible.add(entry);
			}
		}

		if (visible.isEmpty()) {
			UiPainter.text(dl, FontWeight.REGULAR, font(12.5F), contentX, y + px(6.0F), pal.textDim, "No changelog entries match \"" + search.get().trim() + "\".");
			setMaxScroll(y + px(40.0F), top);
			return;
		}

		y = drawSectionTitle("Modrinth Updates (" + visible.size() + ")", y);
		float gap = px(10.0F);
		float innerW = cardW - px(36.0F);

		for (ChangelogManager.Entry entry : visible) {
			ChangelogCardLayout layout = changelogCardLayout(entry, innerW);
			drawChangelogCard(entry, contentX, y, cardW, innerW, layout);
			y += layout.height() + gap;
		}

		setMaxScroll(y - gap + px(8.0F), top);
	}

	private float drawChangelogEmpty(float y, float w, String title, String message) {
		float titlePx = font(15.0F);
		float hintPx = font(11.8F);
		float titleLH = UiPainter.lineHeight(FontWeight.BOLD, titlePx);
		float lineH = UiPainter.lineHeight(FontWeight.REGULAR, hintPx) * 1.12F;
		List<String> hintLines = UiPainter.wrap(FontWeight.REGULAR, hintPx, message, Math.max(px(80.0F), w - px(56.0F)));

		if (hintLines.isEmpty()) {
			hintLines = List.of(message);
		}

		float cardH = px(90.0F) + titleLH + px(10.0F) + hintLines.size() * lineH + px(26.0F);
		float r = cardR();
		UiPainter.rect(dl, contentX, y, w, cardH, r, pal.cardFill);
		UiPainter.rectOutline(dl, contentX + px(0.6F), y + px(0.6F), w - px(1.2F), cardH - px(1.2F), Math.max(0.0F, r - px(0.6F)), pal.cardBorder, px(1.2F));
		float cx = contentX + w * 0.5F;
		float iconCy = y + px(48.0F);
		UiPainter.circle(dl, cx, iconCy, px(26.0F), UiPainter.withAlpha(pal.accent, 0.12F), UiPainter.withAlpha(pal.accent, 0.36F), px(1.3F));
		Icons.draw(dl, Icons.HISTORY, cx, iconCy, px(22.0F), pal.accent, px(1.8F));
		float titleY = y + px(90.0F);
		UiPainter.textCentered(dl, FontWeight.BOLD, titlePx, cx, titleY, pal.text, title);
		float hy = titleY + titleLH + px(10.0F);

		for (String line : hintLines) {
			UiPainter.textCentered(dl, FontWeight.REGULAR, hintPx, cx, hy, pal.textDim, line);
			hy += lineH;
		}

		return y + cardH + px(4.0F);
	}

	private float drawChangelogNotice(float y, float w, String title, String message, int color) {
		float titlePx = font(12.6F);
		float bodyPx = font(11.4F);
		float titleLH = UiPainter.lineHeight(FontWeight.BOLD, titlePx);
		float lineH = UiPainter.lineHeight(FontWeight.REGULAR, bodyPx) * 1.12F;
		float textX = contentX + px(50.0F);
		float maxW = Math.max(px(80.0F), w - px(50.0F) - px(16.0F));
		List<String> lines = UiPainter.wrap(FontWeight.REGULAR, bodyPx, message == null ? "" : message, maxW);

		if (lines.isEmpty()) {
			lines = List.of(message == null ? "" : message);
		}

		float h = px(12.0F) + titleLH + px(4.0F) + lines.size() * lineH + px(12.0F);
		float r = panelR();
		UiPainter.rect(dl, contentX, y, w, h, r, UiPainter.withAlpha(color, 0.10F));
		UiPainter.rectOutline(dl, contentX + px(0.6F), y + px(0.6F), w - px(1.2F), h - px(1.2F), Math.max(0.0F, r - px(0.6F)), UiPainter.withAlpha(color, 0.30F), px(1.1F));
		UiPainter.circle(dl, contentX + px(27.0F), y + h * 0.5F, px(13.0F), UiPainter.withAlpha(color, 0.16F), UiPainter.withAlpha(color, 0.42F), px(1.3F));
		Icons.draw(dl, Icons.INFO, contentX + px(27.0F), y + h * 0.5F, px(15.0F), color, px(1.7F));
		float ty = y + px(12.0F);
		UiPainter.text(dl, FontWeight.BOLD, titlePx, textX, ty, UiPainter.mix(color, pal.text, 0.30F), UiPainter.trim(FontWeight.BOLD, titlePx, title, maxW));
		float ly = ty + titleLH + px(4.0F);

		for (String line : lines) {
			UiPainter.text(dl, FontWeight.REGULAR, bodyPx, textX, ly, pal.textDim, line);
			ly += lineH;
		}

		return y + h;
	}

	private record ChangelogBodyLine(boolean bullet, List<String> lines) {
	}

	private record ChangelogCardLayout(List<String> metaLines, List<ChangelogBodyLine> bodyLines, float height) {
	}

	private ChangelogCardLayout changelogCardLayout(ChangelogManager.Entry entry, float innerW) {
		float metaPx = font(11.0F);
		float metaStep = UiPainter.lineHeight(FontWeight.REGULAR, metaPx) * 1.10F;
		List<String> metaLines = UiPainter.wrap(FontWeight.REGULAR, metaPx, entry.metaLine(), innerW);

		if (metaLines.isEmpty()) {
			metaLines = List.of(entry.metaLine());
		}

		float bodyPx = font(11.8F);
		float bodyLH = UiPainter.lineHeight(FontWeight.REGULAR, bodyPx);
		float bodyStep = bodyLH * 1.10F;
		List<ChangelogBodyLine> bodyLines = new ArrayList<>();
		float bodyH = 0.0F;

		if (entry.lines().isEmpty()) {
			bodyH = bodyLH;
		} else {
			for (ChangelogManager.Line line : entry.lines()) {
				float lineW = Math.max(px(40.0F), innerW - (line.bullet() ? px(16.0F) : 0.0F));
				List<String> wrapped = UiPainter.wrap(FontWeight.REGULAR, bodyPx, line.text(), lineW);

				if (wrapped.isEmpty()) {
					continue;
				}

				bodyLines.add(new ChangelogBodyLine(line.bullet(), wrapped));
				bodyH += wrapped.size() * bodyStep + px(3.0F);
			}
		}

		float h = px(14.0F)
			+ UiPainter.lineHeight(FontWeight.BOLD, font(14.0F))
			+ px(6.0F)
			+ UiPainter.lineHeight(FontWeight.BOLD, font(12.6F))
			+ px(4.0F)
			+ metaLines.size() * metaStep
			+ px(9.0F)
			+ bodyH
			+ px(11.0F);
		return new ChangelogCardLayout(List.copyOf(metaLines), List.copyOf(bodyLines), h);
	}

	private int changelogTypeColor(ChangelogManager.Entry entry) {
		return switch (entry.typeLabel()) {
			case "Beta" -> pal.warning;
			case "Alpha" -> pal.textDim;
			default -> pal.success;
		};
	}

	private void drawChangelogCard(ChangelogManager.Entry entry, float x, float y, float w, float innerW, ChangelogCardLayout layout) {
		float cardH = layout.height();
		float r = cardR();
		UiPainter.rect(dl, x, y, w, cardH, r, pal.cardFill);
		UiPainter.rectOutline(dl, x + px(0.6F), y + px(0.6F), w - px(1.2F), cardH - px(1.2F), Math.max(0.0F, r - px(0.6F)), pal.cardBorder, px(1.2F));
		float left = x + px(18.0F);
		float right = x + w - px(18.0F);
		float ry = y + px(14.0F);
		float projPx = font(14.0F);
		float projLH = UiPainter.lineHeight(FontWeight.BOLD, projPx);
		float datePx = font(10.8F);
		float dateW = entry.date().isBlank() ? 0.0F : UiPainter.textWidth(FontWeight.REGULAR, datePx, entry.date());

		if (dateW > 0.0F) {
			UiPainter.textRight(dl, FontWeight.REGULAR, datePx, right, ry + (projLH - UiPainter.lineHeight(FontWeight.REGULAR, datePx)) * 0.5F, pal.textFaint, entry.date());
		}

		UiPainter.text(dl, FontWeight.BOLD, projPx, left, ry, pal.text, UiPainter.trim(FontWeight.BOLD, projPx, entry.projectTitle(), Math.max(px(60.0F), innerW - dateW - px(12.0F))));
		ry += projLH + px(6.0F);

		float verPx = font(12.6F);
		float verLH = UiPainter.lineHeight(FontWeight.BOLD, verPx);
		String typeLabel = entry.typeLabel();
		float typePx = font(10.0F);
		float chipH = px(19.0F);
		float chipW = UiPainter.textWidth(FontWeight.MEDIUM, typePx, typeLabel) + px(16.0F);
		int typeColor = changelogTypeColor(entry);
		String verLabel = UiPainter.trim(FontWeight.BOLD, verPx, entry.versionLabel(), Math.max(px(60.0F), innerW - chipW - px(8.0F)));
		UiPainter.text(dl, FontWeight.BOLD, verPx, left, ry, UiPainter.mix(pal.textDim, pal.text, 0.45F), verLabel);
		float verW = UiPainter.textWidth(FontWeight.BOLD, verPx, verLabel);
		float chipX = left + verW + px(8.0F);
		chip(chipX, ry + (verLH - chipH) * 0.5F, typeLabel, typePx, typeColor, UiPainter.withAlpha(typeColor, 0.14F), UiPainter.withAlpha(typeColor, 0.28F), px(8.0F), chipH);
		ry += verLH + px(4.0F);

		float metaPx = font(11.0F);
		float metaStep = UiPainter.lineHeight(FontWeight.REGULAR, metaPx) * 1.10F;

		for (String line : layout.metaLines()) {
			UiPainter.text(dl, FontWeight.REGULAR, metaPx, left, ry, pal.textDim, line);
			ry += metaStep;
		}

		ry += px(9.0F);
		float bodyPx = font(11.8F);
		float bodyLH = UiPainter.lineHeight(FontWeight.REGULAR, bodyPx);
		float bodyStep = bodyLH * 1.10F;
		int bodyColor = UiPainter.mix(pal.textDim, pal.text, 0.35F);

		if (entry.lines().isEmpty()) {
			UiPainter.text(dl, FontWeight.REGULAR, bodyPx, left, ry, pal.textFaint, "No changelog text for this version.");
		} else {
			for (ChangelogBodyLine line : layout.bodyLines()) {
				float lx = left;

				if (line.bullet()) {
					UiPainter.circle(dl, left + px(4.0F), ry + bodyLH * 0.5F, px(2.4F), pal.success, 0, 0);
					lx += px(16.0F);
				}

				for (String wrapped : line.lines()) {
					UiPainter.text(dl, FontWeight.REGULAR, bodyPx, lx, ry, bodyColor, wrapped);
					ry += bodyStep;
				}

				ry += px(3.0F);
			}
		}
	}

	private void renderHudPage(float top) {
		float y = top;
		float rightX = contentX + contentW - px(16.0F);
		float rowH = px(54.0F);

		// Drag editor
		y = drawSectionTitle("HUD Editor", y);
		drawRowsPanel(y, rowH);

		if (mouseIn(contentX, y, contentW, rowH) && windowHovered) {
			drawHoverStripe(contentX, y, contentW, rowH);
		}

		float editorBtnW = px(170.0F);
		float editorBtnH = px(32.0F);
		float textMax = Math.max(px(120.0F), contentW - px(32.0F) - editorBtnW - px(20.0F));
		UiPainter.text(dl, FontWeight.MEDIUM, font(13.2F), contentX + px(16.0F), y + px(9.0F), pal.text, "HUD Layout Editor");
		UiPainter.text(dl, FontWeight.REGULAR, font(11.3F), contentX + px(16.0F), y + px(29.0F), pal.textDim, UiPainter.trim(FontWeight.REGULAR, font(11.3F), "Open the editor to drag widgets over the game and move them with the mouse.", textMax));

		if (btn("hudpage#editor", rightX - editorBtnW, y + (rowH - editorBtnH) * 0.5F, editorBtnW, editorBtnH, "Open HUD Editor", Icons.MONITOR, BTN_SOFT, true)) {
			enterHud();
			return;
		}

		y += rowH + px(18.0F);

		// Every widget with all of its settings
		List<Hud.Widget> widgets = CoreLib.hud().widgets();
		y = drawSectionTitle("Widgets (" + widgets.size() + ")", y);

		if (widgets.isEmpty()) {
			UiPainter.text(dl, FontWeight.REGULAR, font(12.2F), contentX + px(2.0F), y + px(4.0F), pal.textDim, "No HUD widgets yet. Modules that call CoreLib.hud() show up here.");
			y += px(38.0F);
		} else {
			float cardH = px(88.0F);
			float gap = px(10.0F);

			for (Hud.Widget widget : widgets) {
				drawHudWidgetCard(widget, contentX, y, contentW, cardH);
				y += cardH + gap;
			}

			y += px(8.0F);
		}

		setMaxScroll(y, top);
	}

	private void drawHudWidgetCard(Hud.Widget widget, float x, float y, float w, float h) {
		String key = widget.moduleId() + ":" + widget.id();
		float r = panelR();
		float rightX = x + w - px(16.0F);
		UiPainter.rect(dl, x, y, w, h, r, pal.rowFill);
		UiPainter.rectOutline(dl, x + px(0.6F), y + px(0.6F), w - px(1.2F), h - px(1.2F), Math.max(0.0F, r - px(0.6F)), pal.rowBorder, px(1.1F));

		String owner = widget.moduleId().equals("corelib") ? "Core Lib" : moduleName(widget.moduleId());
		float labelPx = font(13.2F);
		float labelY = y + px(10.0F);
		String shownLabel = UiPainter.trim(FontWeight.MEDIUM, labelPx, widget.label(), w * 0.45F);
		UiPainter.text(dl, FontWeight.MEDIUM, labelPx, x + px(16.0F), labelY, pal.text, shownLabel);
		float labelW = UiPainter.textWidth(FontWeight.MEDIUM, labelPx, shownLabel);
		float ownerPx = font(11.0F);
		String ownerText = UiPainter.trim(FontWeight.REGULAR, ownerPx, owner + "  ·  " + widget.id(), Math.max(px(60.0F), w * 0.5F - px(50.0F)));
		UiPainter.text(dl, FontWeight.REGULAR, ownerPx, x + px(16.0F) + labelW + px(10.0F), labelY + (UiPainter.lineHeight(FontWeight.MEDIUM, labelPx) - UiPainter.lineHeight(FontWeight.REGULAR, ownerPx)) * 0.5F, pal.textFaint, ownerText);

		float ctrlH = px(28.0F);
		float ctrlCy = y + px(58.0F);
		float labelFp = font(11.8F);
		float anchorX = x + px(16.0F);

		// Anchor
		UiPainter.text(dl, FontWeight.MEDIUM, labelFp, anchorX, ctrlCy - UiPainter.lineHeight(FontWeight.MEDIUM, labelFp) * 0.5F, pal.textDim, "Anchor");
		float pillX = anchorX + px(54.0F);
		float pillW = px(146.0F);
		boolean anchorOpen = dropdownPill("hudpage#anchor#" + key, pillX, ctrlCy - ctrlH * 0.5F, pillW, ctrlH, prettyAnchor(widget.anchor()), true);
		Hud.Anchor[] anchors = Hud.Anchor.values();
		List<String> anchorNames = new ArrayList<>();
		int anchorSel = 0;

		for (int i = 0; i < anchors.length; i++) {
			anchorNames.add(prettyAnchor(anchors[i]));

			if (anchors[i] == widget.anchor()) {
				anchorSel = i;
			}
		}

		optionPopup("hudpage_anchor_" + key, anchorOpen, pillX, ctrlCy + ctrlH * 0.5F + px(6.0F), px(184.0F), anchorNames, anchorSel, picked -> {
			if (picked >= 0 && picked < anchors.length) {
				widget.setAnchor(anchors[picked]);
				CoreLib.hud().save();
			}
		});

		// Scale
		float scaleX = anchorX + px(230.0F);
		UiPainter.text(dl, FontWeight.MEDIUM, labelFp, scaleX, ctrlCy - UiPainter.lineHeight(FontWeight.MEDIUM, labelFp) * 0.5F, pal.textDim, "Scale");
		float minusW = px(28.0F);
		float valW = px(56.0F);
		float plusW = px(28.0F);
		float minusX = scaleX + px(44.0F);
		float valX = minusX + minusW + px(5.0F);
		float plusX = valX + valW + px(5.0F);

		if (btn("hudpage#minus#" + key, minusX, ctrlCy - ctrlH * 0.5F, minusW, ctrlH, "", Icons.MINUS, BTN_GHOST, widget.scale() > 0.5001F)) {
			widget.setScale(widget.scale() - 0.05F);
			CoreLib.hud().save();
		}

		UiPainter.rect(dl, valX, ctrlCy - ctrlH * 0.5F, valW, ctrlH, px(6.0F), pal.inputFill);
		UiPainter.rectOutline(dl, valX + px(0.6F), ctrlCy - ctrlH * 0.5F + px(0.6F), valW - px(1.2F), ctrlH - px(1.2F), px(6.0F), pal.inputBorder, px(1.1F));
		UiPainter.textCenteredBox(dl, FontWeight.MEDIUM, font(11.2F), valX, ctrlCy - ctrlH * 0.5F, valW, ctrlH, pal.text, String.format(Locale.ROOT, "%.2fx", widget.scale()));

		if (btn("hudpage#plus#" + key, plusX, ctrlCy - ctrlH * 0.5F, plusW, ctrlH, "", Icons.PLUS, BTN_GHOST, widget.scale() < 2.999F)) {
			widget.setScale(widget.scale() + 0.05F);
			CoreLib.hud().save();
		}

		// Visible
		float visX = anchorX + px(430.0F);
		UiPainter.text(dl, FontWeight.MEDIUM, labelFp, visX, ctrlCy - UiPainter.lineHeight(FontWeight.MEDIUM, labelFp) * 0.5F, pal.textDim, "Visible");

		if (toggleControl("hudpage#visible#" + key, visX + px(54.0F), ctrlCy - px(11.0F), px(40.0F), px(22.0F), widget.visible(), true)) {
			widget.setVisible(!widget.visible());
			CoreLib.hud().save();
		}

		// Module enabled
		float modX = anchorX + px(560.0F);
		boolean coreWidget = widget.moduleId().equals("corelib");
		boolean moduleOn = coreWidget || CoreLib.isEnabled(widget.moduleId());
		UiPainter.text(dl, FontWeight.MEDIUM, labelFp, modX, ctrlCy - UiPainter.lineHeight(FontWeight.MEDIUM, labelFp) * 0.5F, coreWidget ? pal.textFaint : pal.textDim, "Module");

		if (coreWidget) {
			float alwaysPx = font(11.0F);
			UiPainter.text(dl, FontWeight.REGULAR, alwaysPx, modX + px(56.0F), ctrlCy - UiPainter.lineHeight(FontWeight.REGULAR, alwaysPx) * 0.5F, pal.textFaint, "Always on");
		} else if (toggleControl("hudpage#module#" + key, modX + px(56.0F), ctrlCy - px(11.0F), px(40.0F), px(22.0F), moduleOn, true)) {
			CoreLib.modules().setEnabled(widget.moduleId(), !moduleOn);
		}

		// Position offset and reset
		float resetW = px(92.0F);
		float resetX = rightX - resetW;
		float offPx = font(10.8F);
		UiPainter.textRight(dl, FontWeight.REGULAR, offPx, resetX - px(10.0F), labelY + (UiPainter.lineHeight(FontWeight.MEDIUM, labelPx) - UiPainter.lineHeight(FontWeight.REGULAR, offPx)) * 0.5F, pal.textFaint, "x " + widget.x() + "  ·  y " + widget.y());

		if (btn("hudpage#reset#" + key, resetX, ctrlCy - ctrlH * 0.5F, resetW, ctrlH, "Reset", Icons.RESET, BTN_GHOST, widget.x() != 0 || widget.y() != 0)) {
			widget.setPosition(0, 0);
			CoreLib.hud().save();
		}
	}

	// ------------------------------------------------------------------
	// HUD editor overlay
	// ------------------------------------------------------------------

	private static String prettyAnchor(Hud.Anchor anchor) {
		return switch (anchor) {
			case TOP_LEFT -> "Top Left";
			case TOP_CENTER -> "Top Center";
			case TOP_RIGHT -> "Top Right";
			case CENTER_LEFT -> "Center Left";
			case CENTER -> "Center";
			case CENTER_RIGHT -> "Center Right";
			case BOTTOM_LEFT -> "Bottom Left";
			case BOTTOM_CENTER -> "Bottom Center";
			case BOTTOM_RIGHT -> "Bottom Right";
		};
	}

	private void renderHudOverlay() {
		Minecraft mc = minecraft;

		if (mc == null) {
			return;
		}

		float gs = Math.max(1.0F, mc.getWindow().getGuiScale());
		int vw = mc.getWindow().getGuiScaledWidth();
		int vh = mc.getWindow().getGuiScaledHeight();
		List<Hud.Widget> widgets = CoreLib.hud().widgets();

		if (hudSelected != null && !widgets.contains(hudSelected)) {
			hudSelected = null;
		}

		float panelW = px(300.0F);
		float panelX = uiW - panelW - px(22.0F);
		float panelY = px(22.0F);
		float hintW = px(344.0F);
		float hintH = px(92.0F);
		float hintX = px(24.0F);
		float hintY = uiH - hintH - px(24.0F);
		boolean overPanelArea = mouseIn(panelX - px(6.0F), 0.0F, panelW + px(34.0F), uiH);
		boolean overHint = mouseIn(hintX, hintY, hintW, hintH);
		boolean popupWasOpen = activePopup != null && activePopup.id.equals("hud_anchor");
		boolean mouseDown = ImGui.isMouseDown(0);
		boolean mouseClickedNow = ImGui.isMouseClicked(0);

		if (hudDragging != null) {
			if (!mouseDown) {
				hudDragging = null;
				CoreLib.hud().save();
			} else {
				float dx = (mouseX - hudDragMouseX) / gs;
				float dy = (mouseY - hudDragMouseY) / gs;
				int nx = Math.round(hudDragStartX + dx);
				int ny = Math.round(hudDragStartY + dy);
				nx = Math.max(-vw * 2, Math.min(vw * 2, nx));
				ny = Math.max(-vh * 2, Math.min(vh * 2, ny));
				hudDragging.setPosition(nx, ny);
			}
		}

		if (mouseClickedNow && hudDragging == null && !overPanelArea && !overHint && !popupWasOpen && !suppressHits) {
			for (int i = widgets.size() - 1; i >= 0; i--) {
				Hud.Widget widget = widgets.get(i);
				HudManagerImpl.positionOf(widget, vw, vh, hudScratch);
				float wx = hudScratch[0] * gs;
				float wy = hudScratch[1] * gs;
				float ww = Math.max(px(24.0F), widget.width() * widget.scale() * gs);
				float wh = Math.max(px(18.0F), widget.height() * widget.scale() * gs);

				if (mouseIn(wx, wy, ww, wh)) {
					hudSelected = widget;
					hudDragging = widget;
					hudDragStartX = widget.x();
					hudDragStartY = widget.y();
					hudDragMouseX = mouseX;
					hudDragMouseY = mouseY;
					break;
				}
			}
		}

		// Hint card (top left)
		float hintR = cardR();
		UiPainter.shadow(dl, hintX, hintY, hintW, hintH, hintR, pal.shadow, px(10.0F), px(4.0F));
		UiPainter.rect(dl, hintX, hintY, hintW, hintH, hintR, pal.outerFill);
		UiPainter.rectOutline(dl, hintX + px(0.75F), hintY + px(0.75F), hintW - px(1.5F), hintH - px(1.5F), Math.max(0.0F, hintR - px(0.75F)), pal.outerBorder, px(1.3F));
		UiPainter.text(dl, FontWeight.BOLD, font(15.0F), hintX + px(20.0F), hintY + px(15.0F), pal.text, "HUD");
		float hintPx = font(11.5F);
		float hintLine = UiPainter.lineHeight(FontWeight.REGULAR, hintPx) * 1.06F;
		float hintTextY = hintY + px(38.0F);

		for (String line : UiPainter.wrap(FontWeight.REGULAR, hintPx, "Click a widget to select it, then drag it to move it. Changes save when you let go.", hintW - px(40.0F))) {
			UiPainter.text(dl, FontWeight.REGULAR, hintPx, hintX + px(20.0F), hintTextY, pal.textDim, line);
			hintTextY += hintLine;
		}

		UiPainter.text(dl, FontWeight.REGULAR, font(10.8F), hintX + px(20.0F), hintY + hintH - px(22.0F), pal.textFaint, widgets.size() + (widgets.size() == 1 ? " widget" : " widgets") + "  ·  Esc or Done returns");

		// Widget outlines
		for (Hud.Widget widget : widgets) {
			HudManagerImpl.positionOf(widget, vw, vh, hudScratch);
			float wx = hudScratch[0] * gs;
			float wy = hudScratch[1] * gs;
			float ww = Math.max(px(24.0F), widget.width() * widget.scale() * gs);
			float wh = Math.max(px(18.0F), widget.height() * widget.scale() * gs);
			boolean selected = widget == hudSelected;
			boolean hovered = mouseIn(wx - px(4.0F), wy - px(4.0F), ww + px(8.0F), wh + px(8.0F)) && !overPanelArea && !overHint;
			boolean moduleOn = widget.moduleId().equals("corelib") || CoreLib.isEnabled(widget.moduleId());
			int color = selected ? pal.accent : (hovered ? UiPainter.mix(pal.accent, pal.text, 0.35F) : UiPainter.withAlpha(pal.text, 0.55F));
			int fill = selected ? UiPainter.withAlpha(pal.accent, 0.14F) : (hovered ? UiPainter.withAlpha(pal.accent, 0.08F) : 0);

			if (fill != 0) {
				UiPainter.rect(dl, wx, wy, ww, wh, px(8.0F), fill);
			}

			UiPainter.rectOutline(dl, wx + px(0.75F), wy + px(0.75F), ww - px(1.5F), wh - px(1.5F), px(8.0F), color, selected ? px(2.0F) : px(1.3F));
			String tag = widget.label() + (widget.visible() ? "" : "  ·  hidden") + (moduleOn ? "" : "  ·  module off");
			float tagPx = font(10.5F);
			float tagW = UiPainter.textWidth(FontWeight.MEDIUM, tagPx, tag) + px(14.0F);
			float tagH = px(20.0F);
			float tagX = Math.max(px(4.0F), Math.min(uiW - tagW - px(4.0F), wx));
			float tagY = wy - tagH - px(4.0F);

			if (tagY < px(4.0F)) {
				tagY = Math.min(uiH - tagH - px(4.0F), wy + wh + px(4.0F));
			}

			UiPainter.rect(dl, tagX, tagY, tagW, tagH, px(6.0F), selected ? pal.accent : pal.outerFill);
			UiPainter.rectOutline(dl, tagX + px(0.5F), tagY + px(0.5F), tagW - px(1.0F), tagH - px(1.0F), px(6.0F), selected ? pal.accent : pal.outerBorder, px(1.0F));
			UiPainter.text(dl, FontWeight.MEDIUM, tagPx, tagX + px(7.0F), tagY + (tagH - UiPainter.lineHeight(FontWeight.MEDIUM, tagPx)) * 0.5F, selected ? pal.onAccent : pal.text, tag);
		}

		// Right control panel
		Hud.Widget selected = hudSelected;
		float panelH = selected == null ? px(140.0F) : px(414.0F);
		float panelRadius = panelR();
		UiPainter.shadow(dl, panelX, panelY, panelW, panelH, panelRadius, pal.shadow, px(12.0F), px(5.0F));
		UiPainter.rect(dl, panelX, panelY, panelW, panelH, panelRadius, pal.outerFill);
		UiPainter.rectOutline(dl, panelX + px(0.75F), panelY + px(0.75F), panelW - px(1.5F), panelH - px(1.5F), Math.max(0.0F, panelRadius - px(0.75F)), pal.outerBorder, px(1.3F));
		float pad = px(18.0F);
		float left = panelX + pad;
		float right = panelX + panelW - pad;
		float innerW = panelW - pad * 2.0F;
		float py = panelY + pad;
		UiPainter.text(dl, FontWeight.BOLD, font(16.0F), left, py, pal.text, "HUD Widget");
		float doneW = px(72.0F);
		float doneH = px(30.0F);

		if (btn("hud#done_top", right - doneW, py - px(3.0F), doneW, doneH, "Done", -1, BTN_PRIMARY, true)) {
			finishHud();
			return;
		}

		py += px(34.0F);
		float hintPx2 = font(11.3F);
		float hintLine2 = UiPainter.lineHeight(FontWeight.REGULAR, hintPx2) * 1.06F;
		String hintText = selected == null ? "Select a widget on screen to change its anchor, scale and visibility." : "Drag the widget on screen, or use these controls.";

		for (String line : UiPainter.wrap(FontWeight.REGULAR, hintPx2, hintText, innerW)) {
			UiPainter.text(dl, FontWeight.REGULAR, hintPx2, left, py, pal.textDim, line);
			py += hintLine2;
		}

		py += px(12.0F);
		UiPainter.rect(dl, left, py, innerW, px(1.0F), 0, pal.divider);
		py += px(12.0F);

		if (selected != null) {
			String owner = selected.moduleId().equals("corelib") ? "Core Lib" : moduleName(selected.moduleId());
			UiPainter.text(dl, FontWeight.BOLD, font(14.2F), left, py, pal.text, UiPainter.trim(FontWeight.BOLD, font(14.2F), selected.label(), innerW));
			py += px(20.0F);
			UiPainter.text(dl, FontWeight.REGULAR, font(11.0F), left, py, pal.textFaint, owner + "  ·  " + selected.id());
			py += px(20.0F);
			UiPainter.rect(dl, left, py, innerW, px(1.0F), 0, pal.divider);
			py += px(12.0F);
			float rowLabelPx = font(12.6F);
			float rowLabelLH = UiPainter.lineHeight(FontWeight.MEDIUM, rowLabelPx);
			// Anchor
			float rowCenter = py + px(20.0F);
			float pillW = px(152.0F);
			float pillH = px(28.0F);
			float pillX = right - pillW;
			UiPainter.text(dl, FontWeight.MEDIUM, rowLabelPx, left, rowCenter - rowLabelLH * 0.5F, pal.text, "Anchor");
			boolean anchorOpen = dropdownPill("hud#anchor", pillX, rowCenter - pillH * 0.5F, pillW, pillH, prettyAnchor(selected.anchor()), true);
			Hud.Anchor[] anchors = Hud.Anchor.values();
			List<String> anchorNames = new ArrayList<>();
			int anchorSel = 0;

			for (int i = 0; i < anchors.length; i++) {
				anchorNames.add(prettyAnchor(anchors[i]));

				if (anchors[i] == selected.anchor()) {
					anchorSel = i;
				}
			}

			optionPopup("hud_anchor", anchorOpen, Math.max(px(48.0F), right - px(184.0F)), rowCenter + pillH * 0.5F + px(6.0F), px(184.0F), anchorNames, anchorSel, picked -> {
				if (picked >= 0 && picked < anchors.length) {
					selected.setAnchor(anchors[picked]);
					CoreLib.hud().save();
				}
			});

			py += px(40.0F);

			// Scale
			rowCenter = py + px(22.0F);
			float ctrlH = px(28.0F);
			float minusW = px(28.0F);
			float plusW = px(28.0F);
			float valW = px(60.0F);
			float plusX = right - plusW;
			float valX = plusX - px(6.0F) - valW;
			float minusX = valX - px(6.0F) - minusW;
			UiPainter.text(dl, FontWeight.MEDIUM, rowLabelPx, left, rowCenter - rowLabelLH * 0.5F, pal.text, "Scale");

			if (btn("hud#scale_minus", minusX, rowCenter - ctrlH * 0.5F, minusW, ctrlH, "", Icons.MINUS, BTN_GHOST, selected.scale() > 0.5001F)) {
				selected.setScale(selected.scale() - 0.05F);
				CoreLib.hud().save();
			}

			if (btn("hud#scale_plus", plusX, rowCenter - ctrlH * 0.5F, plusW, ctrlH, "", Icons.PLUS, BTN_GHOST, selected.scale() < 2.999F)) {
				selected.setScale(selected.scale() + 0.05F);
				CoreLib.hud().save();
			}

			UiPainter.rect(dl, valX, rowCenter - ctrlH * 0.5F, valW, ctrlH, px(9.0F), pal.inputFill);
			UiPainter.rectOutline(dl, valX + px(0.6F), rowCenter - ctrlH * 0.5F + px(0.6F), valW - px(1.2F), ctrlH - px(1.2F), px(9.0F), pal.inputBorder, px(1.1F));
			UiPainter.textCenteredBox(dl, FontWeight.MEDIUM, font(11.5F), valX, rowCenter - ctrlH * 0.5F, valW, ctrlH, pal.text, String.format(Locale.ROOT, "%.2fx", selected.scale()));
			py += px(44.0F);

			// Visible
			rowCenter = py + px(20.0F);
			UiPainter.text(dl, FontWeight.MEDIUM, rowLabelPx, left, rowCenter - rowLabelLH * 0.5F, pal.text, "Visible");

			if (toggleControl("hud#visible", right - px(40.0F), rowCenter - px(11.0F), px(40.0F), px(22.0F), selected.visible(), true)) {
				selected.setVisible(!selected.visible());
				CoreLib.hud().save();
			}

			py += px(40.0F);

			// Module switch
			rowCenter = py + px(20.0F);
			boolean coreWidget = selected.moduleId().equals("corelib");
			boolean moduleOn = coreWidget || CoreLib.isEnabled(selected.moduleId());
			UiPainter.text(dl, FontWeight.MEDIUM, rowLabelPx, left, rowCenter - rowLabelLH * 0.5F, coreWidget ? pal.textFaint : pal.text, "Module enabled");

			if (coreWidget) {
				UiPainter.textRight(dl, FontWeight.REGULAR, font(11.0F), right, rowCenter - UiPainter.lineHeight(FontWeight.REGULAR, font(11.0F)) * 0.5F, pal.textFaint, "Always on");
			} else if (toggleControl("hud#module", right - px(40.0F), rowCenter - px(11.0F), px(40.0F), px(22.0F), moduleOn, true)) {
				CoreLib.modules().setEnabled(selected.moduleId(), !moduleOn);
			}

			py += px(42.0F);
			float resetH = px(30.0F);

			if (btn("hud#reset_pos", left, py, innerW, resetH, "Reset Position", Icons.RESET, BTN_GHOST, selected.x() != 0 || selected.y() != 0)) {
				selected.setPosition(0, 0);
				CoreLib.hud().save();
			}

			py += resetH + px(8.0F);

			if (btn("hud#done_bottom", left, py, innerW, px(34.0F), "Done", -1, BTN_PRIMARY, true)) {
				finishHud();
				return;
			}
		}
	}

	// ------------------------------------------------------------------
	// Popup helpers and popup state
	// ------------------------------------------------------------------

	private interface OverlayContent {
		void draw(float ox, float oy, float w);
	}

	private static final class PopupState {
		final String id;
		float x;
		float y;
		final float w;
		float h;

		PopupState(String id, float x, float y, float w, float h) {
			this.id = id;
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
		}
	}

	private float clampPopupX(float x, float w) {
		float pad = px(12.0F);
		float areaX = popupInsideShell ? shellX : 0.0F;
		float areaW = popupInsideShell ? shellW : uiW;
		float min = areaX + pad;
		float max = Math.max(min, areaX + areaW - pad - w);
		return Math.max(min, Math.min(max, x));
	}

	private float clampPopupY(float y, float h) {
		float pad = px(12.0F);
		float areaY = popupInsideShell ? shellY : 0.0F;
		float areaH = popupInsideShell ? shellH : uiH;
		float min = areaY + pad;
		float max = Math.max(min, areaY + areaH - pad - h);
		return Math.max(min, Math.min(max, y));
	}

	/** Closes the in-window popup, if one is open. */
	private void closePopup() {
		activePopup = null;
		pendingOverlay = null;
		closeOverlayAfterDraw = false;
	}

	/**
	 * Returns true when the in-window popup with this id must draw its content
	 * this frame. The first click opens it. It stays open until a click outside,
	 * a wheel scroll or a page change closes it.
	 */
	private boolean popupOpen(String id, boolean clicked, float x, float y, float w, float h) {
		float areaW = popupInsideShell ? shellW : uiW;
		w = Math.min(w, Math.max(px(80.0F), areaW - px(24.0F)));

		if (activePopup == null) {
			if (!clicked || suppressHits) {
				return false;
			}

			float cx = clampPopupX(x, w);
			float cy = clampPopupY(y, h + px(16.0F));
			activePopup = new PopupState(id, cx, cy, w, h);
			return true;
		}

		if (activePopup.id.equals(id)) {
			activePopup.h = h;
			activePopup.x = clampPopupX(activePopup.x, activePopup.w);
			activePopup.y = clampPopupY(activePopup.y, h + px(16.0F));
			return true;
		}

		return false;
	}

	/** Draws the open popup as a glass card inside the window, above the page. */
	private void drawActivePopup() {
		if (activePopup == null) {
			return;
		}

		OverlayContent content = pendingOverlay;
		PopupState popup = activePopup;
		pendingOverlay = null;

		if (content == null) {
			closePopup();
			return;
		}

		float r = cardR();
		float pad = px(8.0F);
		float totalH = popup.h + pad * 2.0F;
		UiPainter.shadow(dl, popup.x, popup.y, popup.w, totalH, r, pal.shadow, px(11.0F), px(5.0F));
		UiPainter.rect(dl, popup.x, popup.y, popup.w, totalH, r, pal.popupFill);
		UiPainter.rectOutline(dl, popup.x + px(0.6F), popup.y + px(0.6F), popup.w - px(1.2F), totalH - px(1.2F), Math.max(0.0F, r - px(0.6F)), pal.popupBorder, px(1.2F));

		inPopupLayer = true;

		try {
			content.draw(popup.x + pad, popup.y + pad, popup.w - pad * 2.0F);
		} finally {
			inPopupLayer = false;
		}

		if (closeOverlayAfterDraw) {
			closePopup();
		}
	}

	private void optionPopup(String popupId, boolean open, float anchorX, float anchorY, float width, List<String> labels, int selected, IntConsumer onPick) {
		float itemH = px(32.0F);
		float gap = px(2.0F);
		float contentH = Math.max(itemH, labels.size() * (itemH + gap) - gap);

		if (!popupOpen(popupId, open, anchorX, anchorY, width, contentH)) {
			return;
		}

		pendingOverlay = (ox, oy, w) -> {
			float fontPx = font(12.5F);

			for (int i = 0; i < labels.size(); i++) {
				float iy = oy + i * (itemH + gap);
				boolean hit = hit("opt#" + popupId + "#" + i, ox, iy, w, itemH);
				boolean hovered = ImGui.isItemHovered();

				float itemR = px(8.0F);

				if (i == selected) {
					UiPainter.rect(dl, ox, iy, w, itemH, itemR, pal.popupSelected);
				} else if (hovered) {
					UiPainter.rect(dl, ox, iy, w, itemH, itemR, pal.popupHover);
				}

				UiPainter.text(dl, FontWeight.MEDIUM, fontPx, ox + px(12.0F), iy + (itemH - UiPainter.lineHeight(FontWeight.MEDIUM, fontPx)) * 0.5F, i == selected ? pal.accent : pal.text, UiPainter.trim(FontWeight.MEDIUM, fontPx, labels.get(i), w - px(42.0F)));

				if (i == selected) {
					Icons.draw(dl, Icons.CHECK, ox + w - px(16.0F), iy + itemH * 0.5F, px(15.0F), pal.accent, px(1.8F));
				}

				if (hit) {
					closeOverlayAfterDraw = true;
					onPick.accept(i);
				}
			}
		};
	}

	private static final class ColorEditor {
		final String popupId;
		final int kind;
		final @Nullable String moduleId;
		final @Nullable String settingId;
		final String listId;
		final String title;
		boolean allowAnimation;
		int primary;
		int secondary;
		Config.Animation animation = Config.Animation.STATIC;
		boolean secondaryActive;
		float h;
		float sat;
		float val;
		float alpha;
		final ImString hex = new ImString(8);

		ColorEditor(String popupId, int kind, @Nullable String moduleId, @Nullable String settingId, String listId, String title) {
			this.popupId = popupId;
			this.kind = kind;
			this.moduleId = moduleId;
			this.settingId = settingId;
			this.listId = listId;
			this.title = title;
		}
	}

	private static final class ListEditor {
		final String popupId;
		final String key;
		final ImString input = new ImString(64);

		ListEditor(String popupId, String key) {
			this.popupId = popupId;
			this.key = key;
		}
	}
}
