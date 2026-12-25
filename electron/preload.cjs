// Ponte mínima e segura: nenhuma API do Node exposta à interface.
const { contextBridge } = require('electron');
contextBridge.exposeInMainWorld('nexus', { platform: process.platform });
