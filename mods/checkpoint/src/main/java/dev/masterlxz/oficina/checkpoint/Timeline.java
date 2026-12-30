package dev.masterlxz.oficina.checkpoint;

/**
 * A checkpoint timeline. Main is always the current timeline; side timelines
 * preserve alternative futures under editable names.
 *
 * @param id      stable id ("main" or "t1", "t2", ...)
 * @param name    display name ("Main" or the editable side timeline name)
 * @param current true only for the Main timeline
 */
public record Timeline(String id, String name, boolean current) {
	public static final String MAIN_ID = "main";
	public static final String MAIN_NAME = "Main";
}
