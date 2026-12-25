# Como publicar uma atualização do BUMBLEE BEE TV

Uma vez só (setup):
1. No GitHub, criar repositório PÚBLICO chamado `bee-tv`.
2. Subir o arquivo `version.json` na raiz dele (branch main).

A cada versão nova:
1. GitHub → repositório bee-tv → Releases → "Draft a new release".
2. Tag: `vX.Y` (ex.: v4.5). Título igual.
3. Anexar o arquivo `BEE-TV-release.apk` da versão.
4. Publicar a release.
5. Editar o `version.json` no repo: versionCode novo, versionName,
   apkUrl apontando pro APK da release e notes curtas. Commitar.

Na TV/celular: abrir o app → ele avisa que tem versão nova →
Configurações → Atualizar app → baixa e abre o instalador →
confirmar. Conta, temas e ajustes ficam (instala por cima).

Regra de ouro: assinar sempre com a MESMA chave. Se trocar a chave,
o Android recusa atualizar por cima e exige desinstalar (perde a
conta salva; exportar backup antes em Configurações → Backup).
