import { describe, expect, it } from 'vitest';
import {
  DEFAULT_MAVEN_URL,
  HalNativeConfigError,
  gradleDependencies,
  gradleRepositoryBlock,
  parseHalNativeConfig,
  resolveArtifact,
} from '../index.js';

const V = { packageVersion: '0.0.17' };
const demo = {
  artifact: 'plugin-generic-demo-lib',
  pluginClass: 'dev.duma.android.hal.plugins.generic.demo.DemoAlphaPlugin',
  exposure: 'shared',
  pluginId: 'demo.alpha',
};

describe('parseHalNativeConfig', () => {
  it('applies defaults for empty input', () => {
    for (const input of [undefined, null, {}]) {
      expect(parseHalNativeConfig(input, V)).toEqual({
        embeddedPlugins: [],
        mavenUrl: DEFAULT_MAVEN_URL,
        sdkVersion: '0.0.17',
        mavenLocal: false,
        extraMavenRepositories: [],
      });
    }
  });

  it('defaults exposure to private and keeps optional fields', () => {
    const c = parseHalNativeConfig(
      { embeddedPlugins: [{ artifact: 'a', pluginClass: 'com.x.P', label: 'L', version: 2 }], sdkVersion: '1.2.3' },
      V,
    );
    expect(c.sdkVersion).toBe('1.2.3');
    expect(c.embeddedPlugins[0]).toEqual({
      artifact: 'a', pluginClass: 'com.x.P', exposure: 'private', label: 'L', version: 2,
    });
  });

  const fail = (input: unknown, re: RegExp) => {
    expect(() => parseHalNativeConfig(input, V)).toThrow(HalNativeConfigError);
    expect(() => parseHalNativeConfig(input, V)).toThrow(re);
  };
  const entry = (patch: Record<string, unknown>) => ({ embeddedPlugins: [demo, { ...demo, pluginClass: 'a.B', pluginId: 'b', ...patch }] });

  it('names the offending entry and field', () => {
    fail(entry({ pluginClass: 'not a class' }), /embeddedPlugins\[1\]\.pluginClass/);
    fail(entry({ pluginClass: 'NoPackage' }), /embeddedPlugins\[1\]\.pluginClass/);
    fail(entry({ artifact: '' }), /embeddedPlugins\[1\]\.artifact/);
    fail(entry({ exposure: 'public' }), /embeddedPlugins\[1\]\.exposure/);
    fail(entry({ version: -1 }), /embeddedPlugins\[1\]\.version/);
    fail(entry({ version: 1.5 }), /embeddedPlugins\[1\]\.version/);
    fail(entry({ label: 3 }), /embeddedPlugins\[1\]\.label/);
    fail(entry({ bogus: 1 }), /embeddedPlugins\[1\]\.bogus/);
    fail({ embeddedPlugins: ['x'] }, /embeddedPlugins\[0\]: must be an object/);
  });

  it('requires pluginId for shared and rejects duplicates', () => {
    fail({ embeddedPlugins: [{ ...demo, pluginId: undefined }] }, /embeddedPlugins\[0\]\.pluginId/);
    fail({ embeddedPlugins: [{ ...demo, pluginId: ' ' }] }, /embeddedPlugins\[0\]\.pluginId/);
    fail(entry({ pluginId: 'demo.alpha' }), /embeddedPlugins\[1\]\.pluginId.*declared twice/);
  });

  it('rejects duplicate pluginClass', () => {
    fail(entry({ pluginClass: demo.pluginClass, pluginId: 'other' }), /embeddedPlugins\[1\]\.pluginClass.*already declared at embeddedPlugins\[0\]/);
  });

  it('rejects more than 16 shared plugins but allows many private', () => {
    const mk = (n: number, exposure: string) =>
      Array.from({ length: n }, (_, i) => ({ artifact: 'a', pluginClass: `p.C${i}`, exposure, pluginId: `id${i}` }));
    expect(parseHalNativeConfig({ embeddedPlugins: mk(16, 'shared') }, V).embeddedPlugins).toHaveLength(16);
    expect(parseHalNativeConfig({ embeddedPlugins: mk(20, 'private') }, V).embeddedPlugins).toHaveLength(20);
    fail({ embeddedPlugins: mk(17, 'shared') }, /At most 16 plugins can be exposed to HAL from one app, got 17/);
  });

  it('validates top-level options', () => {
    fail({ nope: 1 }, /unknown option 'nope'/);
    fail('x', /must be an object/);
    fail({ embeddedPlugins: {} }, /embeddedPlugins: must be an array/);
    fail({ mavenUrl: 'http://x.dev/m' }, /mavenUrl: must use https/);
    fail({ mavenUrl: 'not a url' }, /mavenUrl/);
    fail({ mavenUrl: 'https://x.dev/"m' }, /mavenUrl/);
    fail({ mavenUrl: 5 }, /mavenUrl/);
    fail({ sdkVersion: '1.0 ; evil' }, /sdkVersion/);
    expect(parseHalNativeConfig({ mavenUrl: 'https://m.example/repo' }, V).mavenUrl).toBe('https://m.example/repo');
  });

  it('rejects $ in pluginClass with a hint', () => {
    fail(entry({ pluginClass: 'com.example.Outer$Inner' }), /Outer\.Inner/);
  });

  it('bounds version to a Kotlin Int', () => {
    expect(parseHalNativeConfig(entry({ version: 2147483647 }), V).embeddedPlugins[1].version).toBe(2147483647);
    fail(entry({ version: 3000000000 }), /embeddedPlugins\[1\]\.version/);
    fail(entry({ version: 1e21 }), /embeddedPlugins\[1\]\.version/);
  });

  it('rejects control characters in pluginId and label', () => {
    fail(entry({ label: 'a\nb' }), /embeddedPlugins\[1\]\.label.*control/);
    fail(entry({ pluginId: 'a\u0000b' }), /embeddedPlugins\[1\]\.pluginId.*control/);
    fail(entry({ label: 'a\u007fb' }), /control/);
  });

  it('rejects credentials in repository URLs', () => {
    fail({ mavenUrl: 'https://u:p@x.dev/m' }, /mavenUrl.*credentials.*gradle\.properties/);
    fail({ extraMavenRepositories: ['https://u@x.dev/m'] }, /extraMavenRepositories\[0\].*credentials/);
  });

  it('validates mavenLocal and extraMavenRepositories', () => {
    fail({ mavenLocal: 'yes' }, /mavenLocal: must be a boolean/);
    fail({ extraMavenRepositories: 'x' }, /extraMavenRepositories: must be an array/);
    fail({ extraMavenRepositories: ['http://x.dev'] }, /extraMavenRepositories\[0\]: must use https or file/);
    fail({ extraMavenRepositories: ['https://ok.dev', 3] }, /extraMavenRepositories\[1\]/);
    fail({ extraMavenRepositories: ['file:///a b'] }, /extraMavenRepositories\[0\]/);
    fail({ extraMavenRepositories: ['ftp://x'] }, /extraMavenRepositories\[0\]/);
    const c = parseHalNativeConfig(
      { mavenLocal: true, extraMavenRepositories: ['file:///repo/build/maven', 'https://x.dev/m'] },
      V,
    );
    expect(c.mavenLocal).toBe(true);
    expect(c.extraMavenRepositories).toEqual(['file:///repo/build/maven', 'https://x.dev/m']);
  });
});

describe('resolveArtifact', () => {
  it('expands short names and passes full coordinates through', () => {
    expect(resolveArtifact('plugin-x', '0.0.17')).toBe('dev.duma.android.hal:plugin-x:0.0.17');
    expect(resolveArtifact('com.acme:thing:1.0-rc.1', '0.0.17')).toBe('com.acme:thing:1.0-rc.1');
  });
  it('rejects anything else', () => {
    for (const bad of ['', 'a:b', 'a:b:c:d', 'a b', 'a:b:1"', ':b:1', 'a:b:', '../x', "x'y"]) {
      expect(() => resolveArtifact(bad, '1')).toThrow(HalNativeConfigError);
    }
  });
});

describe('gradle', () => {
  it('orders and de-duplicates dependencies', () => {
    const c = parseHalNativeConfig(
      {
        embeddedPlugins: [
          demo,
          { artifact: 'dev.duma.android.hal:plugin-generic-demo-lib:0.0.17', pluginClass: 'a.B' },
          { artifact: 'plugin-other', pluginClass: 'a.C' },
        ],
      },
      V,
    );
    expect(gradleDependencies(c)).toEqual([
      'dev.duma.android.hal:hal-client-bridge:0.0.17',
      'dev.duma.android.hal:hal-client-embedded:0.0.17',
      'dev.duma.android.hal:hal-client-provider:0.0.17',
      'dev.duma.android.hal:plugin-generic-demo-lib:0.0.17',
      'dev.duma.android.hal:plugin-other:0.0.17',
    ]);
  });

  it('adds only what is needed', () => {
    expect(gradleDependencies(parseHalNativeConfig({}, V))).toEqual(['dev.duma.android.hal:hal-client-bridge:0.0.17']);
    const priv = parseHalNativeConfig({ embeddedPlugins: [{ artifact: 'p', pluginClass: 'a.B' }] }, V);
    expect(gradleDependencies(priv)).toEqual([
      'dev.duma.android.hal:hal-client-bridge:0.0.17',
      'dev.duma.android.hal:hal-client-embedded:0.0.17',
      'dev.duma.android.hal:p:0.0.17',
    ]);
  });

  it('names the entry for a bad artifact', () => {
    const c = parseHalNativeConfig({ embeddedPlugins: [{ artifact: 'p', pluginClass: 'a.B' }] }, V);
    c.embeddedPlugins[0].artifact = 'a:b';
    expect(() => gradleDependencies(c)).toThrow(/embeddedPlugins\[0\]\.artifact/);
  });

  it('builds repository blocks in both dialects', () => {
    expect(gradleRepositoryBlock(parseHalNativeConfig({}, V))).toEqual({
      kotlin: 'maven { url = uri("https://hal-registry.duma.dev/maven") }',
      groovy: "maven { url 'https://hal-registry.duma.dev/maven' }",
    });
  });

  it('puts mavenLocal first and extras after the HAL repo, without duplicates', () => {
    const c = parseHalNativeConfig(
      { mavenLocal: true, extraMavenRepositories: ['file:///r/m', DEFAULT_MAVEN_URL, 'file:///r/m'] },
      V,
    );
    const b = gradleRepositoryBlock(c);
    expect(b.kotlin).toBe(
      'mavenLocal()\nmaven { url = uri("https://hal-registry.duma.dev/maven") }\nmaven { url = uri("file:///r/m") }',
    );
    expect(b.groovy).toBe(
      "mavenLocal()\nmaven { url 'https://hal-registry.duma.dev/maven' }\nmaven { url 'file:///r/m' }",
    );
    expect(gradleRepositoryBlock(c)).toEqual(b);
    expect(b.kotlin.endsWith('\n')).toBe(false);
  });
});
