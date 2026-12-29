package dev.masterlxz.oficina.versoes;

/**
 * Uma versão guardada do mundo (um commit do Git).
 *
 * @param hash    hash completo do commit
 * @param date    data em ISO 8601, como o Git devolveu
 * @param message nome dado à versão
 */
public record Snapshot(String hash, String date, String message) {
}
