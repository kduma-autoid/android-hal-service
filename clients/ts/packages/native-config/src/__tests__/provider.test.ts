import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  escapeAapt2,
  escapeXml,
  parseHalNativeConfig,
  providerServices,
  providerServicesFromPlugins,
  providerServicesXml,
  providerServicesXmlFromPlugins,
  type ProviderPluginDeclaration,
} from '../index.js';

interface Case {
  name: string;
  baseIndent: string;
  plugins: ProviderPluginDeclaration[];
  expectedXml?: string;
  expectedError?: string;
}
const fixture = JSON.parse(
  readFileSync(join(dirname(fileURLToPath(import.meta.url)), '../../contract/provider-manifest.json'), 'utf8'),
) as { cases: Case[] };

describe('provider-manifest contract fixture', () => {
  it('has the required breadth', () => {
    expect(fixture.cases.length).toBeGreaterThanOrEqual(8);
    expect(fixture.cases.some((c) => c.expectedError)).toBe(true);
  });
  for (const c of fixture.cases) {
    it(c.name, () => {
      if (c.expectedError !== undefined) {
        expect(() => providerServicesXmlFromPlugins(c.plugins, c.baseIndent)).toThrow(c.expectedError);
      } else {
        expect(providerServicesXmlFromPlugins(c.plugins, c.baseIndent)).toBe(c.expectedXml);
      }
    });
  }
});

describe('escaping', () => {
  it('aapt2 only', () => {
    expect(escapeAapt2('@x')).toBe('\\@x');
    expect(escapeAapt2('?y')).toBe('\\?y');
    expect(escapeAapt2('#z')).toBe('\\#z');
    expect(escapeAapt2('a\\b')).toBe('a\\\\b');
    expect(escapeAapt2('\\@')).toBe('\\\\@');
    expect(escapeAapt2('a@b')).toBe('a@b');
    expect(escapeAapt2('')).toBe('');
  });
  it('xml only', () => {
    expect(escapeXml(`&<>"'`)).toBe('&amp;&lt;&gt;&quot;&apos;');
  });
});

describe('plugin-list validation', () => {
  it('bounds numbers', () => {
    expect(() => providerServicesFromPlugins([{ pluginId: 'a', version: 3000000000 }])).toThrow(/version/);
    expect(() => providerServicesFromPlugins([{ pluginId: 'a', version: 1e21 }])).toThrow(/version/);
    expect(() => providerServicesFromPlugins([{ pluginId: 'a', build: { versionCode: 1e21 } }])).toThrow(/versionCode/);
    expect(() => providerServicesFromPlugins([{ pluginId: 'a', build: { versionCode: 3000000000 } }])).not.toThrow();
  });
  it('rejects control characters', () => {
    expect(() => providerServicesFromPlugins([{ pluginId: 'a\nb' }])).toThrow(/control/);
    expect(() => providerServicesFromPlugins([{ pluginId: 'a', label: 'x\ty' }])).toThrow(/label.*control/);
    expect(() => providerServicesFromPlugins([{ pluginId: 'a', build: { versionCode: 1, versionName: '1\r' } }])).toThrow(/versionName.*control/);
  });
});

describe('structured form', () => {
  it('is aapt2-escaped but not XML-escaped', () => {
    const [s] = providerServicesFromPlugins([{ pluginId: '@a&b', label: 'x<y', build: { versionCode: 3, versionName: '1.0' } }]);
    expect(s).toEqual({
      name: 'dev.duma.android.hal.client.provider.HalPluginSlot0',
      exported: true,
      intentAction: 'dev.duma.android.hal.HARDWARE_PLUGIN',
      metaData: [
        { name: 'plugin.id', value: '\\@a&b' },
        { name: 'plugin.source', value: 'app_embedded' },
        { name: 'plugin.version', value: '0' },
        { name: 'plugin.build.versionCode', value: '3' },
        { name: 'plugin.build.versionName', value: '1.0' },
        { name: 'plugin.label', value: 'x<y' },
      ],
    });
  });

  it('agrees with the XML form for every fixture case', () => {
    for (const c of fixture.cases.filter((x) => x.expectedXml !== undefined)) {
      const xml = providerServicesFromPlugins(c.plugins)
        .map((s) => s.metaData.map((m) => escapeXml(m.value)).join('|'))
        .join('\n');
      const fromXml = [...c.expectedXml!.matchAll(/<service[\s\S]*?<\/service>/g)]
        .map((m) => [...m[0].matchAll(/android:name="plugin[^"]*" android:value="([^"]*)"/g)].map((v) => v[1]).join('|'))
        .join('\n');
      expect(xml).toBe(fromXml);
    }
  });
});

describe('from config', () => {
  const c = parseHalNativeConfig(
    {
      embeddedPlugins: [
        { artifact: 'a', pluginClass: 'p.Private' },
        { artifact: 'b', pluginClass: 'p.S1', exposure: 'shared', pluginId: 'one', version: 4 },
        { artifact: 'c', pluginClass: 'p.S2', exposure: 'shared', pluginId: 'two', label: 'Two' },
      ],
    },
    { packageVersion: '0.0.17' },
  );
  it('slots follow shared-plugin order and skip private plugins', () => {
    const s = providerServices(c);
    expect(s.map((x) => x.name.slice(-14))).toEqual(['HalPluginSlot0', 'HalPluginSlot1']);
    expect(s[0].metaData.find((m) => m.name === 'plugin.version')?.value).toBe('4');
  });
  it('xml equals the plugin-list generator', () => {
    expect(providerServicesXml(c, '    ')).toBe(
      providerServicesXmlFromPlugins([{ pluginId: 'one', version: 4 }, { pluginId: 'two', label: 'Two' }], '    '),
    );
  });
  it('is empty without shared plugins', () => {
    expect(providerServicesXml(parseHalNativeConfig({}, { packageVersion: '1' }))).toBe('');
  });
});
