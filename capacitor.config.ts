import type { CapacitorConfig } from '@capacitor/cli';
const config: CapacitorConfig = {
  appId: 'br.com.nexustv.app',
  appName: 'BUMBLEE BEE TV',
  webDir: 'dist',
  backgroundColor: '#080808',
  android: { allowMixedContent: true },
  server: { androidScheme: 'https', cleartext: true },
  plugins: { CapacitorHttp: { enabled: true } },
};
export default config;
