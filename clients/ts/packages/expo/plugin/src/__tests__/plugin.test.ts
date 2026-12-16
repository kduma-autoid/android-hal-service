import { cpSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { XML, compileModsAsync } from 'expo/config-plugins';
import { GENERATED_REGISTRY_RELATIVE_PATH, providerServicesXml } from '@kduma-autoid/hal-client-native-config';
import { afterEach, describe, expect, it } from 'vitest';
import withHalClient from '../index.js';
import type { HalClientPluginOptions } from '../index.js';
import { packageVersion } from '../options.js';

const PKG_VERSION = (JSON.parse(readFileSync(join(__dirname, '..', '..', '..', 'package.json'), 'utf8')) as { version: string }).version;
/** Snapshots stay valid across releases: the package version is replaced by a placeholder (it is asserted explicitly). */
const unversioned = (text: string) => text.split(PKG_VERSION).join('<package-version>');
const FIXTURE = join(__dirname, 'fixtures', 'android');
const roots: string[] = [];

/** A project root with the Expo SDK 58 bare template's Android files (`android/` only). */
function project(): string {
  const root = mkdtempSync(join(tmpdir(), 'hal-expo-plugin-'));
  roots.push(root);
  cpSync(FIXTURE, join(root, 'android'), { recursive: true });
  return root;
}

afterEach(() => {
  for (const r of roots.splice(0)) rmSync(r, { recursive: true, force: true });
});

async function prebuild(root: string, options?: HalClientPluginOptions): Promise<void> {
  const config = withHalClient({ name: 'demo', slug: 'demo', android: { package: 'dev.test.app' } }, options);
  await compileModsAsync(config, { projectRoot: root, platforms: ['android'] });
}

const read = (root: string, rel: string) => readFileSync(join(root, 'android', rel), 'utf8');
const PROJECT_GRADLE = 'build.gradle';
const APP_GRADLE = 'app/build.gradle';
const MANIFEST = 'app/src/main/AndroidManifest.xml';
const REGISTRY = GENERATED_REGISTRY_RELATIVE_PATH;

const DEMO: HalClientPluginOptions = {
  embeddedPlugins: [
    {
      artifact: 'plugin-generic-demo-lib',
      pluginClass: 'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
      exposure: 'shared',
      pluginId: 'demo.alpha',
      label: 'Demo Alpha',
    },
  ],
};

function snapshotOf(root: string): Record<string, string | null> {
  const out: Record<string, string | null> = {};
  for (const rel of [PROJECT_GRADLE, APP_GRADLE, MANIFEST, REGISTRY]) {
    out[rel] = existsSync(join(root, 'android', rel)) ? read(root, rel) : null;
  }
  return out;
}

describe('config plugin: no options', () => {
  it('adds the repository and the bridge dependency only', async () => {
    const root = project();
    await prebuild(root);
    const v = packageVersion();
    expect(v).toBe(PKG_VERSION);
    expect(v).toMatch(/^\d+\.\d+\.\d+$/);

    expect(read(root, PROJECT_GRADLE)).toContain(
      [
        '// <hal:hal-client-expo.repositories>',
        'allprojects {',
        '  repositories {',
        "    maven { url 'https://hal-registry.duma.dev/maven' }",
        '  }',
        '}',
        '// </hal:hal-client-expo.repositories>',
      ].join('\n'),
    );
    expect(read(root, APP_GRADLE)).toContain(
      [
        'dependencies {',
        '    // <hal:hal-client-expo.dependencies>',
        `    implementation("dev.duma.android.hal:hal-client-bridge:${v}")`,
        '    // </hal:hal-client-expo.dependencies>',
      ].join('\n'),
    );
    expect(read(root, MANIFEST)).not.toContain('HalPluginSlot');
    expect(existsSync(join(root, 'android', REGISTRY))).toBe(false);
  });

  it('leaves everything else of the template untouched', async () => {
    const root = project();
    await prebuild(root);
    const strip = (text: string) => {
      let inside = false;
      return text
        .split('\n')
        .filter((line) => {
          if (/^\s*\/\/ <hal:/.test(line)) inside = true;
          const keep = !inside;
          if (/^\s*\/\/ <\/hal:/.test(line)) inside = false;
          return keep;
        })
        .join('\n');
    };
    // The only difference to the template is our marked blocks (the project file ends with the added block).
    expect(strip(read(root, PROJECT_GRADLE)).trimEnd()).toBe(readFileSync(join(FIXTURE, PROJECT_GRADLE), 'utf8').trimEnd());
    expect(strip(read(root, APP_GRADLE))).toBe(readFileSync(join(FIXTURE, APP_GRADLE), 'utf8'));
  });
});

describe('config plugin: demo.alpha as shared plugin (plan 14 example)', () => {
  it('patches gradle, manifest and registry', async () => {
    const root = project();
    await prebuild(root, { ...DEMO, mavenLocal: true });

    expect(read(root, PROJECT_GRADLE)).toMatchInlineSnapshot(`
      "// Top-level build file where you can add configuration options common to all sub-projects/modules.

      buildscript {
        repositories {
          google()
          mavenCentral()
        }
        dependencies {
          classpath('com.android.tools.build:gradle')
          classpath('com.facebook.react:react-native-gradle-plugin')
          def kotlinVersion = findProperty('android.kotlinVersion')
          classpath(kotlinVersion ? "org.jetbrains.kotlin:kotlin-gradle-plugin:$kotlinVersion" : 'org.jetbrains.kotlin:kotlin-gradle-plugin')
        }
      }

      allprojects {
        repositories {
          google()
          mavenCentral()
          maven { url 'https://www.jitpack.io' }
        }
      }

      apply plugin: "expo-root-project"
      apply plugin: "com.facebook.react.rootproject"
      // <hal:hal-client-expo.repositories>
      allprojects {
        repositories {
          mavenLocal()
          maven { url 'https://hal-registry.duma.dev/maven' }
        }
      }
      // </hal:hal-client-expo.repositories>
      "
    `);

    const appGradle = read(root, APP_GRADLE);
    const deps = appGradle.slice(appGradle.indexOf('// <hal:hal-client-expo.dependencies>'), appGradle.indexOf('// </hal:hal-client-expo.dependencies>'));
    expect(deps).toContain(`hal-client-bridge:${PKG_VERSION}"`);
    expect(unversioned(deps)).toMatchInlineSnapshot(`
      "// <hal:hal-client-expo.dependencies>
          implementation("dev.duma.android.hal:hal-client-bridge:<package-version>")
          implementation("dev.duma.android.hal:hal-client-embedded:<package-version>")
          implementation("dev.duma.android.hal:hal-client-provider:<package-version>")
          implementation("dev.duma.android.hal:plugin-generic-demo-lib:<package-version>")
          "
    `);

    expect(read(root, MANIFEST)).toMatchInlineSnapshot(`
      "<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
        <uses-permission android:name="android.permission.INTERNET"/>
        <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32" tools:replace="android:maxSdkVersion"/>
        <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/>
        <uses-permission android:name="android.permission.VIBRATE"/>
        <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="32" tools:replace="android:maxSdkVersion"/>
        <queries>
          <intent>
            <action android:name="android.intent.action.VIEW"/>
            <category android:name="android.intent.category.BROWSABLE"/>
            <data android:scheme="https"/>
          </intent>
        </queries>
        <application android:name=".MainApplication" android:label="@string/app_name" android:icon="@mipmap/ic_launcher" android:roundIcon="@mipmap/ic_launcher_round" android:allowBackup="false" android:theme="@style/AppTheme" android:supportsRtl="true">
          <service android:name="dev.duma.android.hal.client.provider.HalPluginSlot0" android:exported="true">
            <intent-filter>
              <action android:name="dev.duma.android.hal.HARDWARE_PLUGIN"/>
            </intent-filter>
            <meta-data android:name="plugin.id" android:value="demo.alpha"/>
            <meta-data android:name="plugin.source" android:value="app_embedded"/>
            <meta-data android:name="plugin.version" android:value="0"/>
            <meta-data android:name="plugin.label" android:value="Demo Alpha"/>
          </service>
          <activity android:name=".MainActivity" android:configChanges="keyboard|keyboardHidden|orientation|screenSize|screenLayout|uiMode|smallestScreenSize|assetsPaths" android:launchMode="singleTask" android:windowSoftInputMode="adjustResize" android:theme="@style/Theme.App.SplashScreen" android:exported="true">
            <intent-filter>
              <action android:name="android.intent.action.MAIN"/>
              <category android:name="android.intent.category.LAUNCHER"/>
            </intent-filter>
          </activity>
        </application>
      </manifest>"
    `);

    expect(read(root, REGISTRY)).toMatchInlineSnapshot(`
      "// Generated by @kduma-autoid/hal-client-native-config — do not edit.
      package dev.duma.android.hal.generated

      import android.app.Application
      import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
      import dev.duma.android.hal.client.embedded.PluginExposure

      object HalGeneratedPlugins {
          @JvmStatic
          fun install(application: Application) {
              HalEmbeddedPlugins.install(application) {
                  register(factory = { dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin() }, exposure = PluginExposure.SHARED)
              }
          }
      }
      "
    `);
  });

  it('emits the same services (attributes, escaping) as the shared XML generator', async () => {
    const root = project();
    const label = '@Demo & <Alpha> "x" \\ \'y\'';
    const plugin = { ...DEMO.embeddedPlugins![0], label, version: 3 };
    await prebuild(root, { embeddedPlugins: [plugin] });
    const generated = providerServicesXml({
      embeddedPlugins: [{ ...plugin, exposure: 'shared' }],
      mavenUrl: '',
      sdkVersion: '',
      mavenLocal: false,
      extraMavenRepositories: [],
    });
    // Parse both: pretty-printing differs, the parsed tree (names, values after XML unescaping) must not.
    const services = async (xml: string) =>
      ((await XML.parseXMLAsync(xml)) as { manifest: { application: Array<{ service?: unknown[] }> } }).manifest
        .application[0].service;
    const mine = await services(read(root, MANIFEST));
    const expected = await services(`<manifest><application>${generated}</application></manifest>`);
    expect(mine).toEqual(expected);
    expect(JSON.stringify(mine)).toContain('\\\\@Demo');
  });

  it('is idempotent: prebuilding twice (and a third time) gives identical files', async () => {
    const root = project();
    await prebuild(root, DEMO);
    const first = snapshotOf(root);
    await prebuild(root, DEMO);
    expect(snapshotOf(root)).toEqual(first);
    await prebuild(root, DEMO);
    expect(snapshotOf(root)).toEqual(first);
    expect(first[MANIFEST]!.match(/HalPluginSlot0/g)).toHaveLength(1);
    expect(first[PROJECT_GRADLE]!.match(/<hal:hal-client-expo.repositories>/g)).toHaveLength(1);
  });

  it('a private plugin gets gradle entries and a registry but no provider service', async () => {
    const root = project();
    await prebuild(root, {
      embeddedPlugins: [{ artifact: 'dev.example:my-plugin:1.2.3', pluginClass: 'com.example.MyPlugin' }],
    });
    expect(read(root, APP_GRADLE)).toContain('implementation("dev.example:my-plugin:1.2.3")');
    expect(read(root, APP_GRADLE)).toContain('hal-client-embedded');
    expect(read(root, APP_GRADLE)).not.toContain('hal-client-provider');
    expect(read(root, MANIFEST)).not.toContain('HalPluginSlot');
    expect(read(root, REGISTRY)).toContain('exposure = PluginExposure.PRIVATE');
  });
});

describe('config plugin: changing and removing embedded plugins', () => {
  it('removes services, the registry file and plugin dependencies when the plugins go away', async () => {
    const root = project();
    const pristine = snapshotOf(root);
    await prebuild(root, DEMO);
    expect(read(root, MANIFEST)).toContain('HalPluginSlot0');
    expect(existsSync(join(root, 'android', REGISTRY))).toBe(true);

    await prebuild(root);
    expect(read(root, MANIFEST)).not.toContain('HalPluginSlot');
    expect(read(root, MANIFEST)).not.toContain('<service');
    expect(existsSync(join(root, 'android', REGISTRY))).toBe(false);
    expect(read(root, APP_GRADLE)).not.toContain('plugin-generic-demo-lib');
    expect(read(root, APP_GRADLE)).not.toContain('hal-client-provider');
    // Back to "no options" output == a project that never had plugins.
    const clean = project();
    await prebuild(clean);
    expect(snapshotOf(root)).toEqual(snapshotOf(clean));
    expect(pristine[REGISTRY]).toBeNull();
  });

  it('replaces the services of removed or reordered shared plugins (slot = config order)', async () => {
    const root = project();
    const two: HalClientPluginOptions = {
      embeddedPlugins: [
        { artifact: 'a-lib', pluginClass: 'com.a.A', exposure: 'shared', pluginId: 'a' },
        { artifact: 'b-lib', pluginClass: 'com.b.B', exposure: 'shared', pluginId: 'b' },
      ],
    };
    await prebuild(root, two);
    expect(read(root, MANIFEST)).toContain('HalPluginSlot1');
    await prebuild(root, { embeddedPlugins: [two.embeddedPlugins![1]] });
    const manifest = read(root, MANIFEST);
    expect(manifest).not.toContain('HalPluginSlot1');
    expect(manifest).toContain('android:value="b"');
    expect(manifest).not.toContain('android:value="a"');
  });

  it('keeps foreign services in place and only manages its own slots', async () => {
    const root = project();
    const manifestPath = join(root, 'android', MANIFEST);
    const original = readFileSync(manifestPath, 'utf8');
    writeFileSync(
      manifestPath,
      original.replace(
        '</application>',
        '    <service android:name="com.example.OtherService" android:exported="false"/>\n  </application>',
      ),
    );
    await prebuild(root, DEMO);
    await prebuild(root, DEMO);
    const manifest = read(root, MANIFEST);
    expect(manifest.match(/com\.example\.OtherService/g)).toHaveLength(1);
    expect(manifest.match(/HalPluginSlot0/g)).toHaveLength(1);
    expect(manifest.indexOf('OtherService')).toBeLessThan(manifest.indexOf('HalPluginSlot0'));
    // The rest of the manifest (permissions, activity, queries) is untouched.
    expect(manifest).toContain('android.permission.INTERNET');
    expect(manifest).toContain('android:name=".MainActivity"');
  });

  it('refuses to overwrite a registry file the tool did not generate', async () => {
    const root = project();
    const file = join(root, 'android', REGISTRY);
    // A user-owned file at the generated location.
    mkdirSync(join(file, '..'), { recursive: true });
    writeFileSync(file, 'package dev.duma.android.hal.generated\n// mine\n');
    await expect(prebuild(root, DEMO)).rejects.toThrow(/not generated/);
    expect(readFileSync(file, 'utf8')).toContain('// mine');
  });
});

describe('config plugin: options', () => {
  it('names the offending entry for invalid options', () => {
    expect(() =>
      withHalClient({ name: 'x', slug: 'x' }, { embeddedPlugins: [{ artifact: 'a', pluginClass: 'not a class' }] }),
    ).toThrow(/hal-client-expo: invalid plugin options: .*embeddedPlugins\[0\]\.pluginClass/);
    expect(() =>
      withHalClient(
        { name: 'x', slug: 'x' },
        { embeddedPlugins: [{ artifact: 'a', pluginClass: 'com.a.A', exposure: 'shared' }] },
      ),
    ).toThrow(/pluginId/);
    expect(() => withHalClient({ name: 'x', slug: 'x' }, { bogus: true } as never)).toThrow(/unknown option 'bogus'/);
  });

  it('sdkVersion, mavenUrl and extra repositories reach the gradle files', async () => {
    const root = project();
    await prebuild(root, {
      sdkVersion: '1.2.3',
      mavenUrl: 'https://maven.example.com/hal',
      extraMavenRepositories: ['file:///opt/repo'],
    });
    expect(read(root, APP_GRADLE)).toContain('hal-client-bridge:1.2.3');
    const gradle = read(root, PROJECT_GRADLE);
    expect(gradle).toContain("maven { url 'https://maven.example.com/hal' }");
    expect(gradle).toContain("maven { url 'file:///opt/repo' }");
    expect(gradle).not.toContain('mavenLocal()');
  });

  it('no options at all (bare plugin string in app.json) is valid', async () => {
    const root = project();
    await expect(prebuild(root, undefined)).resolves.toBeUndefined();
  });
});
