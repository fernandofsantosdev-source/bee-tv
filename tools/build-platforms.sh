#!/bin/bash
# Gera os pacotes de TV Samsung (Tizen .wgt), LG (webOS .ipk) e a PWA
# (docs/app, iOS/Android pelo navegador) a partir do build web (dist/).
# Uso: npm run build && bash tools/build-platforms.sh [versao]
set -e
cd "$(dirname "$0")/.."
VERSION="${1:-9.48}"
[ -f dist/index.html ] || { echo "rode npm run build antes"; exit 1; }
mkdir -p release

# --- Samsung Tizen (.wgt = zip com config.xml na raiz) ---
rm -rf /tmp/bee-tizen && mkdir -p /tmp/bee-tizen
cp -r dist/* /tmp/bee-tizen/
cp platforms/tizen/config.xml /tmp/bee-tizen/
cp docs/logo.png /tmp/bee-tizen/icon.png
(cd /tmp/bee-tizen && zip -q -r "$OLDPWD/release/BEE-TV-Samsung-Tizen-$VERSION.wgt" .)
echo "release/BEE-TV-Samsung-Tizen-$VERSION.wgt"

# --- LG webOS (.ipk = ar com debian-binary + control.tar.gz + data.tar.gz) ---
rm -rf /tmp/bee-webos && mkdir -p /tmp/bee-webos/data/usr/palm/applications/br.com.nexustv.app /tmp/bee-webos/control
cp -r dist/* /tmp/bee-webos/data/usr/palm/applications/br.com.nexustv.app/
cp platforms/webos/appinfo.json /tmp/bee-webos/data/usr/palm/applications/br.com.nexustv.app/
cp docs/logo.png /tmp/bee-webos/data/usr/palm/applications/br.com.nexustv.app/icon.png
cat > /tmp/bee-webos/control/control <<EOF
Package: br.com.nexustv.app
Version: $VERSION.0
Section: misc
Priority: optional
Architecture: all
Maintainer: Fernando Fernandes Santos
Description: BUMBLEE BEE TV player IPTV
EOF
echo "2.0" > /tmp/bee-webos/debian-binary
(cd /tmp/bee-webos/control && tar czf ../control.tar.gz .)
(cd /tmp/bee-webos/data && tar czf ../data.tar.gz .)
rm -f "release/BEE-TV-LG-webOS-$VERSION.ipk"
(cd /tmp/bee-webos && ar rcs "$OLDPWD/release/BEE-TV-LG-webOS-$VERSION.ipk" debian-binary control.tar.gz data.tar.gz)
echo "release/BEE-TV-LG-webOS-$VERSION.ipk"

# --- PWA (docs/app): iOS/Android pelo navegador, adicionar a tela inicial ---
rm -rf docs/app && mkdir -p docs/app
cp -r dist/* docs/app/
cat > docs/app/manifest.webmanifest <<EOF
{
  "name": "BUMBLEE BEE TV",
  "short_name": "BEE TV",
  "start_url": ".",
  "display": "standalone",
  "orientation": "landscape",
  "background_color": "#070707",
  "theme_color": "#070707",
  "icons": [{ "src": "logo.png", "sizes": "512x512", "type": "image/png" }]
}
EOF
cat > docs/app/sw.js <<'EOF'
self.addEventListener('install', e => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(clients.claim()));
self.addEventListener('fetch', e => { /* rede primeiro: lista sempre fresca */ });
EOF
python3 - <<'PY'
import re
p = 'docs/app/index.html'
html = open(p).read()
extra = ('<link rel="manifest" href="manifest.webmanifest">'
         '<meta name="apple-mobile-web-app-capable" content="yes">'
         '<meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">'
         '<link rel="apple-touch-icon" href="logo.png">'
         '<script>if("serviceWorker" in navigator){navigator.serviceWorker.register("sw.js")}</script>')
html = html.replace('</head>', extra + '</head>')
open(p, 'w').write(html)
print('docs/app (PWA) pronta')
PY
ls -lh release/BEE-TV-Samsung-Tizen-$VERSION.wgt release/BEE-TV-LG-webOS-$VERSION.ipk
