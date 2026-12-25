# BEE TV — Relatório de entrega (24/12/2026)

## Artefatos gerados e verificados

| Artefato | Tamanho | Verificação |
|---|---|---|
| `release/BEE TV Setup 1.0.0.exe` (instalador Windows NSIS x64) | 85 MB | Compilado com makensis a partir do app Electron empacotado (`release/win-unpacked/BEE TV.exe`) |
| `release/BEE TV-debug.apk` | 4,2 MB | `aapt dump badging`: `br.com.nexustv.app`, versionName 1.0, minSdk 23, targetSdk 35; `apksigner verify` OK (chave debug) |
| `release/BEE TV-release.apk` | 3,3 MB | zipalign + `apksigner sign/verify` OK, assinado com chave de teste |
| `release/nexus-test.keystore` | — | Chave de **teste** (alias `nexus`, senha `nexus123`). Para publicar, gere sua própria chave e nunca a compartilhe |
| Projeto-fonte completo | `bee-tv-fonte.zip` | React + TypeScript + Vite + Capacitor + Electron |

## Testes executados

`npm test` (Vitest) — **11/11 passando**:

- M3U: parsing de EXTINF/logo/tvg-id/categoria, classificação filme/série/ao vivo, rejeição de arquivo inválido
- EPG/XMLTV: parsing de programas/horários/descrição, programa atual e próximo
- Xtream: montagem de URLs de stream, validação de conexão (aceita/rejeita), carregamento de categorias/canais/filmes/séries com fetch mockado
- Persistência: favoritos salvam/recarregam, histórico sem duplicar, estado corrompido volta ao padrão

Build web (`npm run build`, TypeScript + Vite) concluído sem erros.
APK compilado com Gradle 8.11.1 + JDK 21 + Android SDK 35 (Capacitor 7).
Instalador Windows compilado com Electron 36 + NSIS.

**Não executado**: instalação em emulador Android e em Windows real (ambiente Linux
sem emulador/Windows). Os APKs foram validados por `aapt`/`apksigner`; o instalador,
pela compilação NSIS completa. Teste de reprodução usa os streams públicos da
demonstração (Mux/Apple/Blender) — nenhum conteúdo comercial incluído.

## Funcionalidades concluídas

- Identidade visual Netflix-like: fundo `#080808`, destaque `#E50914`, carrosséis, cards, hero, pt-BR, responsivo
- Início (destaque, continuar assistindo, favoritos, recentes), TV ao vivo, Filmes, Séries, Favoritos, busca e categorias
- M3U por URL e arquivo local (EXTINF, tvg-id, logo, group-title, tratamento de inválido)
- Xtream Codes: validação, categorias, canais, filmes, séries, temporadas/episódios, sinopse de filme
- EPG/XMLTV: grade, agora/a seguir nos cards e no detalhe, associação por tvg-id
- Player HLS integrado: tela cheia, play/pause, volume, progresso VOD, troca rápida de canal,
  áudio/legendas quando disponíveis, loading, erro com retry e recuperação de rede, atalhos de teclado
- Configurações: fontes (adicionar/recarregar/remover), favoritos, histórico, limpar cache/dados,
  buffer, perfis locais
- Persistência local; credenciais só no aparelho e só para o servidor informado
- Android via Capacitor (APK debug + release assinado) e Windows via Electron (instalador NSIS),
  compartilhando o mesmo código React/TypeScript

## Pendentes / próximos passos honestos

1. **Player nativo para codecs** (HEVC/MKV/AVI): hoje usa o player da WebView/Electron (HLS/H.264).
   Próximo passo: Media3/ExoPlayer no Android e libmpv no Windows.
2. **SQLite**: persistência atual é localStorage (isolada em `src/lib/store.ts` para troca).
3. **Armazenamento seguro de credenciais** (Keystore/Credential Manager) para distribuição comercial.
4. **Ícone próprio** do app (hoje ícone padrão do Electron/Capacitor) e assinatura Windows (certificado).
5. **Arquivo M3U local** precisa ser reimportado ao reabrir (limitação WebView); URL/Xtream recarregam sozinhos.
6. Testes em aparelho Android e Windows reais, e ajuste fino de foco/controle remoto para Android TV.
