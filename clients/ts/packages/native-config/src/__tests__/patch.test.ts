import { describe, expect, it } from 'vitest';
import { HalNativeConfigError, upsertBlock } from '../index.js';

const gradle = `android {\n    defaultConfig {\n    }\n}\n`;

describe('upsertBlock', () => {
  it('inserts after an anchor with markers and indent', () => {
    const out = upsertBlock(gradle, 'deps', 'a()\nb()', { after: 'android {' }, { indent: '    ' });
    expect(out).toBe(`android {\n    // <hal:deps>\n    a()\n    b()\n    // </hal:deps>\n    defaultConfig {\n    }\n}\n`);
  });

  it('is idempotent and replaces in place', () => {
    const once = upsertBlock(gradle, 'deps', 'a()', { after: 'android {' }, { indent: '  ' });
    expect(upsertBlock(once, 'deps', 'a()', { after: 'android {' }, { indent: '  ' })).toBe(once);
    const changed = upsertBlock(once, 'deps', 'z()', 'end', { indent: 'ignored' });
    expect(changed).toBe(`android {\n  // <hal:deps>\n  z()\n  // </hal:deps>\n    defaultConfig {\n    }\n}\n`);
  });

  it('removes the block when empty, restoring the original', () => {
    const once = upsertBlock(gradle, 'deps', 'a()', { before: 'defaultConfig' });
    expect(upsertBlock(once, 'deps', '', 'end')).toBe(gradle);
    expect(upsertBlock(gradle, 'deps', '  \n', 'end')).toBe(gradle);
  });

  it('supports start/end anchors and keeps the trailing newline', () => {
    expect(upsertBlock('x\n', 'm', 'b', 'end')).toBe('x\n// <hal:m>\nb\n// </hal:m>\n');
    expect(upsertBlock('x\n', 'm', 'b', 'start')).toBe('// <hal:m>\nb\n// </hal:m>\nx\n');
  });

  it('supports xml markers and regex anchors', () => {
    const xml = '<application>\n</application>\n';
    const out = upsertBlock(xml, 'svc', '<service/>', { after: /<application\b/ }, { comment: 'xml', indent: '    ' });
    expect(out).toBe('<application>\n    <!-- <hal:svc> -->\n    <service/>\n    <!-- </hal:svc> -->\n</application>\n');
    expect(upsertBlock(out, 'svc', '', 'end', { comment: 'xml' })).toBe(xml);
  });

  it('preserves CRLF', () => {
    const out = upsertBlock('a\r\nb\r\n', 'm', 'x', { after: 'a' });
    expect(out).toBe('a\r\n// <hal:m>\r\nx\r\n// </hal:m>\r\nb\r\n');
  });

  it('errors on missing anchor, unclosed marker and bad id', () => {
    expect(() => upsertBlock('x', 'm', 'b', { after: 'nope' })).toThrow(HalNativeConfigError);
    expect(() => upsertBlock('// <hal:m>\nx', 'm', 'b', 'end')).toThrow(/no closing/);
    expect(() => upsertBlock('x', 'a b', 'b', 'end')).toThrow(/invalid marker id/);
  });

  it('rejects duplicated markers, naming the file', () => {
    const dup = '// <hal:m>\na\n// </hal:m>\nx\n// <hal:m>\nb\n// </hal:m>\n';
    expect(() => upsertBlock(dup, 'm', 'c', 'end', { file: 'build.gradle' })).toThrow(/more than once in build\.gradle/);
    expect(() => upsertBlock(dup, 'm', '', 'end')).toThrow(/more than once/);
  });

  it('keeps untouched line endings in a mixed-EOL file', () => {
    const mixed = 'a\r\nb\nc\r\nd\r\n';
    const out = upsertBlock(mixed, 'm', 'x', { after: 'b' });
    expect(out).toBe('a\r\nb\n// <hal:m>\r\nx\r\n// </hal:m>\r\nc\r\nd\r\n');
    const replaced = upsertBlock(out, 'm', 'y', 'end');
    expect(replaced).toBe('a\r\nb\n// <hal:m>\r\ny\r\n// </hal:m>\r\nc\r\nd\r\n');
    expect(upsertBlock(replaced, 'm', '', 'end')).toBe(mixed);
  });

  it('appends to a file without a trailing newline', () => {
    expect(upsertBlock('x', 'm', 'b', 'end')).toBe('x\n// <hal:m>\nb\n// </hal:m>');
  });
});

describe('upsertBlock trailing whitespace trimming', () => {
  /** The text between the markers, i.e. the inserted (trimmed + indented) block. */
  const inner = (block: string) => {
    const out = upsertBlock(gradle, 'ws', block, { after: 'android {' });
    const m = /\/\/ <hal:ws>\n([\s\S]*?)\n\s*\/\/ <\/hal:ws>/.exec(out);
    return m![1];
  };

  it('removes trailing spaces, tabs and newlines but keeps inner whitespace', () => {
    expect(inner('a()\n  b( 1 )  \t\r\n\n \t')).toBe('a()\n  b( 1 )');
    expect(inner('a( \t 1 )\n\n')).toBe('a( \t 1 )');
  });

  it('handles a pathological run of spaces in linear time', () => {
    expect(inner('a()' + ' '.repeat(100_000) + 'x')).toBe('a()' + ' '.repeat(100_000) + 'x');
    expect(inner('a()' + ' '.repeat(100_000))).toBe('a()');
  });
});
