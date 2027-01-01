package dev.masterlxz.oficina.checkpoint;

/**
 * A saved checkpoint of the world (a Git commit).
 *
 * @param hash    full commit hash
 * @param date    ISO 8601 date, as returned by Git
 * @param message display name (edited label from checkpoint-meta/names, or the commit subject)
 */
public record Checkpoint(String hash, String date, String message) {
}
