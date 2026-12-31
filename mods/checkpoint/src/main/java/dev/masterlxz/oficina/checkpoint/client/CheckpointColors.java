package dev.masterlxz.oficina.checkpoint.client;

/**
 * ARGB colors (with alpha) for GuiGraphicsExtractor text, timeline drawing and panels.
 * The source of truth is {@code site/style.css} (the "oficina à noite" palette); the
 * colors that map to CSS variables are checked against it by {@code CheckpointColorsTest}.
 */
public final class CheckpointColors {
	public static final int WHITE = 0xFFEDE7D9; // --paper
	public static final int GRAY = 0xFF9AA6AF; // --muted
	public static final int DARK_GRAY = 0xFF4A545C; // --muted dimmed for secondary hints
	public static final int RED = 0xFFE08A74; // --danger
	public static final int YELLOW = 0xFFE6D475; // --node
	public static final int GREEN = 0xFF78DD8F; // --current
	public static final int BRASS = 0xFFD7A95A; // --brass
	public static final int CARD = 0xDD171E24; // --panel
	public static final int CARD_HOVER = 0xDD1D262D; // --panel-2
	public static final int CARD_SELECTED = 0xDD334257; // --select (20%, floor per channel) over --panel-2
	public static final int CARD_BORDER = 0xFF303B44; // --line
	public static final int CARD_BORDER_SELECTED = 0xFF8FB3FF; // --select
	public static final int CARD_BORDER_CURRENT = 0xFF78DD8F; // --current
	public static final int TIMELINE_LINE = 0xFF303B44; // --line
	public static final int NODE = 0xFFD7A95A; // --brass
	public static final int NODE_CURRENT = 0xFF78DD8F; // --current
	public static final int NODE_SELECTED = 0xFFE6D475; // --node

	private CheckpointColors() {
	}
}
