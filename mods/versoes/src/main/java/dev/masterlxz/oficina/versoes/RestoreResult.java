package dev.masterlxz.oficina.versoes;

import java.util.Optional;

/**
 * Resultado de voltar o mundo para uma versão antiga.
 *
 * @param target        versão escolhida
 * @param backupHash    hash da versão de segurança criada antes (vazio se não havia mudança)
 * @param restoreHash   hash da nova versão que representa a volta (vazio se o mundo já estava nela)
 * @param alreadyAtTarget verdadeiro se o mundo já estava no conteúdo da versão escolhida
 * @param backupName    nome usado para a versão de segurança (existe mesmo quando backupHash está vazio)
 */
public record RestoreResult(
		Snapshot target,
		Optional<String> backupHash,
		Optional<String> restoreHash,
		boolean alreadyAtTarget,
		String backupName) {
}
