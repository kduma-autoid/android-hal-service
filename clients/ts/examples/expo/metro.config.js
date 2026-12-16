// Metro setup for an example that lives next to (not inside) the clients/ts pnpm workspace:
// the SDK packages are `link:`ed to their built `dist`, so Metro has to look through the symlinks.
const path = require('node:path');
const { getDefaultConfig } = require('expo/metro-config');

const projectRoot = __dirname;
const tsRoot = path.resolve(projectRoot, '..', '..');

/** @type {import('expo/metro-config').MetroConfig} */
const config = getDefaultConfig(projectRoot);

// Linked packages (and their sources/dist) live outside the project root.
config.watchFolders = [...(config.watchFolders ?? []), path.join(tsRoot, 'packages')];

// Resolve every bare import from this app's node_modules only. Without this the linked
// `packages/expo` would pick up its *own* `expo` / `react-native` (a second copy installed for the
// SDK's tests), and two React Native copies in one bundle break at runtime.
config.resolver.nodeModulesPaths = [path.join(projectRoot, 'node_modules')];
config.resolver.disableHierarchicalLookup = true;

module.exports = config;
