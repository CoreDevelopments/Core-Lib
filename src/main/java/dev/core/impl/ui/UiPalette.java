package dev.core.impl.ui;

import dev.core.api.theme.GlassStyle;
import dev.core.api.theme.Theme;
import dev.core.impl.imgui.UiPainter;

/** Glass palette computed from the active theme and glass finish. All colors are ARGB. */
public final class UiPalette {
	public final Theme theme;
	public final GlassStyle glass;
	public final boolean light;

	public int accent;
	public int onAccent;
	public int text;
	public int textDim;
	public int textFaint;
	public int success;
	public int warning;
	public int error;
	public int info;

	public int outerFill;
	public int outerBorder;
	public int outerHighlight;

	public int navHover;
	public int navSelected;
	public int navSelectedBorder;

	public int rowFill;
	public int rowAlt;
	public int rowHover;
	public int rowBorder;

	public int cardFill;
	public int cardHover;
	public int cardBorder;
	public int cardHoverBorder;

	public int inputFill;
	public int inputHover;
	public int inputBorder;

	public int toggleOff;
	public int sliderTrack;

	public int popupFill;
	public int popupBorder;
	public int popupHover;
	public int popupSelected;


	public int pillFill;
	public int pillHover;
	public int pillBorder;
	public int pillText;

	public int divider;
	public int scrollbar;
	public int scrollbarHover;
	public int shadow;

	public UiPalette(Theme theme) {
		this(theme, theme.light() ? GlassStyle.LIGHT : GlassStyle.DARK);
	}

	public UiPalette(Theme theme, GlassStyle glass) {
		this.theme = theme;
		this.glass = glass == null ? GlassStyle.LIGHT : glass;
		this.light = this.glass.usesLightColors();

		this.accent = theme.accent();
		this.onAccent = 0xFFFFFFFF;
		this.text = theme.text();
		this.textDim = theme.textDim();
		this.textFaint = UiPainter.withAlpha(theme.textDim(), 0.72F);
		this.success = theme.success();
		this.warning = theme.warning();
		this.error = theme.error();
		this.info = theme.accent();

		switch (this.glass) {
			case LIGHT -> applyLight(theme, accent);
			case WHITE -> applyWhite(theme, accent);
			case GRAY -> applyGray(theme, accent);
			default -> applyDark(theme, accent);
		}
	}

	/** Tinted frosted glass: the original light lavender-style look, colored by the theme. */
	private void applyLight(Theme theme, int accent) {
		int white = 0xFFFFFFFF;
		this.outerFill = UiPainter.withAlpha(UiPainter.mix(theme.background(), white, 0.32F), 0.70F);
		this.outerBorder = UiPainter.withAlpha(white, 0.55F);
		this.outerHighlight = UiPainter.withAlpha(white, 0.22F);
		this.navHover = UiPainter.withAlpha(white, 0.26F);
		this.navSelected = UiPainter.withAlpha(UiPainter.mix(theme.background(), theme.text(), 0.32F), 0.42F);
		this.navSelectedBorder = UiPainter.withAlpha(UiPainter.mix(theme.text(), white, 0.25F), 0.28F);
		this.rowFill = UiPainter.withAlpha(white, 0.28F);
		this.rowAlt = UiPainter.withAlpha(white, 0.14F);
		this.rowHover = UiPainter.withAlpha(white, 0.40F);
		this.rowBorder = UiPainter.withAlpha(white, 0.55F);
		this.cardFill = UiPainter.withAlpha(UiPainter.mix(theme.panel(), theme.background(), 0.25F), 0.55F);
		this.cardHover = UiPainter.withAlpha(UiPainter.mix(theme.panel(), white, 0.45F), 0.72F);
		this.cardBorder = UiPainter.withAlpha(white, 0.55F);
		this.cardHoverBorder = UiPainter.withAlpha(UiPainter.mix(white, accent, 0.5F), 0.85F);
		this.inputFill = UiPainter.withAlpha(white, 0.28F);
		this.inputHover = UiPainter.withAlpha(white, 0.40F);
		this.inputBorder = UiPainter.withAlpha(white, 0.55F);
		this.toggleOff = UiPainter.withAlpha(UiPainter.mix(theme.background(), theme.textDim(), 0.35F), 0.42F);
		this.sliderTrack = UiPainter.withAlpha(UiPainter.mix(theme.background(), theme.textDim(), 0.25F), 0.36F);
		this.popupFill = UiPainter.withAlpha(UiPainter.mix(theme.panel(), white, 0.45F), 0.985F);
		this.popupBorder = UiPainter.withAlpha(white, 0.85F);
		this.popupHover = UiPainter.withAlpha(UiPainter.mix(theme.background(), white, 0.25F), 0.42F);
		this.popupSelected = UiPainter.withAlpha(accent, 0.14F);
		this.pillFill = UiPainter.withAlpha(white, 0.34F);
		this.pillHover = UiPainter.withAlpha(white, 0.52F);
		this.pillBorder = UiPainter.withAlpha(white, 0.62F);
		this.pillText = theme.text();
		this.divider = UiPainter.withAlpha(theme.textDim(), 0.22F);
		this.scrollbar = UiPainter.withAlpha(theme.textDim(), 0.38F);
		this.scrollbarHover = UiPainter.withAlpha(theme.textDim(), 0.60F);
		this.shadow = UiPainter.rgba(30, 22, 70, 0.28F);
	}

	/** Bright white frosted glass with thin cool borders and dark text. */
	private void applyWhite(Theme theme, int accent) {
		int white = 0xFFFFFFFF;
		this.outerFill = UiPainter.withAlpha(UiPainter.mix(white, theme.panel(), 0.10F), 0.80F);
		this.outerBorder = UiPainter.withAlpha(white, 0.90F);
		this.outerHighlight = UiPainter.withAlpha(white, 0.40F);
		this.navHover = UiPainter.withAlpha(white, 0.55F);
		this.navSelected = UiPainter.withAlpha(UiPainter.mix(white, accent, 0.16F), 0.62F);
		this.navSelectedBorder = UiPainter.withAlpha(accent, 0.35F);
		this.rowFill = UiPainter.withAlpha(white, 0.50F);
		this.rowAlt = UiPainter.withAlpha(white, 0.28F);
		this.rowHover = UiPainter.withAlpha(white, 0.72F);
		this.rowBorder = UiPainter.withAlpha(theme.textDim(), 0.20F);
		this.cardFill = UiPainter.withAlpha(white, 0.55F);
		this.cardHover = UiPainter.withAlpha(white, 0.82F);
		this.cardBorder = UiPainter.withAlpha(theme.textDim(), 0.20F);
		this.cardHoverBorder = UiPainter.withAlpha(accent, 0.65F);
		this.inputFill = UiPainter.withAlpha(white, 0.58F);
		this.inputHover = UiPainter.withAlpha(white, 0.78F);
		this.inputBorder = UiPainter.withAlpha(theme.textDim(), 0.26F);
		this.toggleOff = UiPainter.withAlpha(UiPainter.mix(theme.background(), theme.textDim(), 0.35F), 0.30F);
		this.sliderTrack = UiPainter.withAlpha(UiPainter.mix(theme.background(), theme.textDim(), 0.25F), 0.26F);
		this.popupFill = UiPainter.withAlpha(UiPainter.mix(white, theme.panel(), 0.06F), 0.985F);
		this.popupBorder = UiPainter.withAlpha(theme.textDim(), 0.28F);
		this.popupHover = UiPainter.withAlpha(theme.textDim(), 0.14F);
		this.popupSelected = UiPainter.withAlpha(accent, 0.16F);
		this.pillFill = UiPainter.withAlpha(white, 0.58F);
		this.pillHover = UiPainter.withAlpha(white, 0.82F);
		this.pillBorder = UiPainter.withAlpha(theme.textDim(), 0.26F);
		this.pillText = theme.text();
		this.divider = UiPainter.withAlpha(theme.textDim(), 0.20F);
		this.scrollbar = UiPainter.withAlpha(theme.textDim(), 0.32F);
		this.scrollbarHover = UiPainter.withAlpha(theme.textDim(), 0.52F);
		this.shadow = UiPainter.rgba(20, 32, 64, 0.26F);
	}

	/** Neutral smoky gray glass with light text, colored only by the accent. */
	private void applyGray(Theme theme, int accent) {
		int white = 0xFFFFFFFF;
		this.outerFill = UiPainter.rgba(54, 58, 66, 0.86F);
		this.outerBorder = UiPainter.withAlpha(white, 0.16F);
		this.outerHighlight = UiPainter.withAlpha(white, 0.08F);
		this.navHover = UiPainter.withAlpha(white, 0.09F);
		this.navSelected = UiPainter.withAlpha(accent, 0.26F);
		this.navSelectedBorder = UiPainter.withAlpha(accent, 0.45F);
		this.rowFill = UiPainter.withAlpha(white, 0.06F);
		this.rowAlt = UiPainter.withAlpha(white, 0.035F);
		this.rowHover = UiPainter.withAlpha(white, 0.11F);
		this.rowBorder = UiPainter.withAlpha(white, 0.09F);
		this.cardFill = UiPainter.withAlpha(white, 0.065F);
		this.cardHover = UiPainter.withAlpha(white, 0.11F);
		this.cardBorder = UiPainter.withAlpha(white, 0.12F);
		this.cardHoverBorder = UiPainter.withAlpha(accent, 0.60F);
		this.inputFill = UiPainter.withAlpha(white, 0.08F);
		this.inputHover = UiPainter.withAlpha(white, 0.12F);
		this.inputBorder = UiPainter.withAlpha(white, 0.14F);
		this.toggleOff = UiPainter.withAlpha(white, 0.20F);
		this.sliderTrack = UiPainter.withAlpha(white, 0.16F);
		this.popupFill = UiPainter.rgba(60, 65, 74, 0.985F);
		this.popupBorder = UiPainter.withAlpha(white, 0.16F);
		this.popupHover = UiPainter.withAlpha(white, 0.09F);
		this.popupSelected = UiPainter.withAlpha(accent, 0.20F);
		this.pillFill = UiPainter.withAlpha(white, 0.09F);
		this.pillHover = UiPainter.withAlpha(white, 0.15F);
		this.pillBorder = UiPainter.withAlpha(white, 0.15F);
		this.pillText = theme.text();
		this.divider = UiPainter.withAlpha(white, 0.10F);
		this.scrollbar = UiPainter.withAlpha(white, 0.22F);
		this.scrollbarHover = UiPainter.withAlpha(white, 0.36F);
		this.shadow = UiPainter.rgba(0, 0, 0, 0.40F);
	}

	/** Dark tinted glass: deep theme-colored panels with light text. */
	private void applyDark(Theme theme, int accent) {
		int white = 0xFFFFFFFF;
		this.outerFill = UiPainter.withAlpha(UiPainter.mix(theme.panel(), theme.background(), 0.35F), 0.82F);
		this.outerBorder = UiPainter.withAlpha(white, 0.13F);
		this.outerHighlight = UiPainter.withAlpha(white, 0.06F);
		this.navHover = UiPainter.withAlpha(white, 0.07F);
		this.navSelected = UiPainter.withAlpha(accent, 0.22F);
		this.navSelectedBorder = UiPainter.withAlpha(accent, 0.40F);
		this.rowFill = UiPainter.withAlpha(white, 0.05F);
		this.rowAlt = UiPainter.withAlpha(white, 0.028F);
		this.rowHover = UiPainter.withAlpha(white, 0.09F);
		this.rowBorder = UiPainter.withAlpha(white, 0.07F);
		this.cardFill = UiPainter.withAlpha(white, 0.045F);
		this.cardHover = UiPainter.withAlpha(white, 0.085F);
		this.cardBorder = UiPainter.withAlpha(white, 0.10F);
		this.cardHoverBorder = UiPainter.withAlpha(accent, 0.55F);
		this.inputFill = UiPainter.withAlpha(white, 0.06F);
		this.inputHover = UiPainter.withAlpha(white, 0.10F);
		this.inputBorder = UiPainter.withAlpha(white, 0.10F);
		this.toggleOff = UiPainter.withAlpha(white, 0.15F);
		this.sliderTrack = UiPainter.withAlpha(white, 0.12F);
		this.popupFill = UiPainter.withAlpha(UiPainter.mix(theme.panel(), theme.panelAlt(), 0.5F), 0.97F);
		this.popupBorder = UiPainter.withAlpha(white, 0.14F);
		this.popupHover = UiPainter.withAlpha(white, 0.08F);
		this.popupSelected = UiPainter.withAlpha(accent, 0.18F);
		this.pillFill = UiPainter.withAlpha(white, 0.07F);
		this.pillHover = UiPainter.withAlpha(white, 0.13F);
		this.pillBorder = UiPainter.withAlpha(white, 0.12F);
		this.pillText = theme.text();
		this.divider = UiPainter.withAlpha(white, 0.08F);
		this.scrollbar = UiPainter.withAlpha(white, 0.18F);
		this.scrollbarHover = UiPainter.withAlpha(white, 0.32F);
		this.shadow = UiPainter.rgba(0, 0, 0, 0.42F);
	}
}
