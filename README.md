# BEE TV

Cliente IPTV multiplataforma (Android, Windows e Web) com experiência inspirada na Netflix:
fundo `#080808`, destaque `#E50914`, carrosséis, cards com capas e interface em pt-BR.

> Use somente listas, contas e transmissões que você está autorizado a acessar.
> O app não inclui canais comerciais nem listas de terceiros. A demonstração usa
> streams públicos de teste (Mux, Apple e curtas open movie da Blender Foundation).

## Funcionalidades

- **Início**: destaque, continuar assistindo, favoritos, TV ao vivo, filmes, séries, recentes
- **TV ao vivo**: canais, categorias, busca, favoritos, logos, troca rápida (setas ↑/↓), programa atual/próximo
- **Filmes e séries**: capas, sinopses, categorias, busca, temporadas e episódios (Xtream)
- **M3U**: importação por URL ou arquivo local, `EXTINF`, `tvg-id`, `tvg-logo`, `group-title`
- **Xtream Codes**: validação de conexão, categorias, canais, filmes, séries e episódios
- **EPG/XMLTV**: grade, programa atual/próximo, associação por `tvg-id`
- **Player**: HLS (hls.js / nativo), tela cheia, play/pause, volume, progresso (VOD),
  áudio/legendas quando disponíveis, recuperação de erro de rede, atalhos de teclado
  (espaço, ←/→ ±10s, ↑/↓ troca canal, F tela cheia, Esc volta)
- **Configurações**: fontes, favoritos, histórico, cache, buffer, perfis locais
- **Persistência**: dados locais no aparelho (localStorage da WebView/Electron)

### Segurança das credenciais

Usuário/senha Xtream ficam salvos **apenas no aparelho** e são enviados somente ao
servidor informado pelo usuário. Nada é registrado em logs nem enviado a terceiros.
Para distribuição comercial, recomenda-se migrar para armazenamento seguro nativo
(Android Keystore / Windows Credential Manager) via plugin do Capacitor/Electron.

### Limitações conhecidas

- Codecs dependem da plataforma: H.264/AAC e HLS funcionam amplamente; HEVC/MKV/AVI
  podem não tocar no player web/Electron/Android WebView. Para esses formatos, o passo
  seguinte é um player nativo (Media3/ExoPlayer no Android, libmpv/VLC no Windows).
- Arquivo M3U local precisa ser reimportado ao reabrir o app (limitação do navegador/WebView).
- EPG de servidor Xtream via `xmltv.php` pode ser informado manualmente no campo EPG.
- Persistência atual é localStorage, não SQLite (a interface de dados está isolada em
  `src/lib/store.ts` para troca futura).

## Desenvolvimento

Pré-requisitos: Node 20+, JDK 17 e Android SDK (para o APK).

```bash
npm install
npm run dev        # web em http://localhost:5173
npm test           # testes (Vitest)
npm run build      # build web em dist/
npm run electron   # app desktop (após o build)
```

## Compilação

### Windows (instalador)

```bash
npm run build
npx electron-builder --win dir --x64   # gera release/win-unpacked
# instalador NSIS (no Linux usa o makensis; no Windows, electron-builder --win nsis)
makensis build/installer.nsi           # gera release/BEE TV Setup 1.0.0.exe
```

### Android (APK)

```bash
export JAVA_HOME=/caminho/do/jdk17
export ANDROID_HOME=/caminho/do/android-sdk
npm run apk:debug     # android/app/build/outputs/apk/debug/app-debug.apk
npm run apk:release   # release (assinatura abaixo)
```

Assinatura de release própria:

```bash
keytool -genkeypair -v -keystore nexus-release.keystore -alias nexus \
  -keyalg RSA -keysize 2048 -validity 10000
```

Depois configure `signingConfigs` em `android/app/build.gradle` apontando para a
keystore (senhas via variáveis de ambiente/arquivo fora do repositório) e rode
`npm run apk:release`. **Não** publique a keystore nem as senhas.

## Estrutura

```
src/
  App.tsx          interface (início, ao vivo, filmes, séries, detalhe, player, configurações)
  types.ts         tipos compartilhados
  lib/m3u.ts       parser M3U
  lib/xtream.ts    cliente Xtream Codes
  lib/epg.ts       parser XMLTV
  lib/store.ts     persistência local (fontes, favoritos, histórico, perfis)
  lib/demo.ts      conteúdo de demonstração legal
electron/          processo principal do Windows
android/           projeto Capacitor/Android
tests/             testes automatizados
build/installer.nsi  instalador Windows (NSIS)
```
