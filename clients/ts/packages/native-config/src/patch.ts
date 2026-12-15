import { HalNativeConfigError } from './errors.js';

export type CommentStyle = 'slash' | 'xml';

export type BlockAnchor =
  | 'start'
  | 'end'
  | { after: string | RegExp }
  | { before: string | RegExp };

export interface UpsertBlockOptions {
  /** `slash` (`// <hal:id>`, default; Gradle/Kotlin/Java) or `xml` (`<!-- <hal:id> -->`). */
  comment?: CommentStyle;
  /** Indentation prepended to marker and block lines on first insertion (default: none). */
  indent?: string;
  /** File name used in error messages. */
  file?: string;
}

function markers(id: string, style: CommentStyle): { open: string; close: string } {
  return style === 'xml'
    ? { open: `<!-- <hal:${id}> -->`, close: `<!-- </hal:${id}> -->` }
    : { open: `// <hal:${id}>`, close: `// </hal:${id}>` };
}

function lineMatches(line: string, pattern: string | RegExp): boolean {
  return typeof pattern === 'string' ? line.includes(pattern) : new RegExp(pattern.source, pattern.flags.replace(/[gy]/g, '')).test(line);
}

interface Line {
  text: string;
  /** Original line terminator ('' for an unterminated last line). */
  eol: string;
}

function splitLines(text: string): Line[] {
  const out: Line[] = [];
  const re = /([^\r\n]*)(\r\n|\n|$)/g;
  let m: RegExpExecArray | null;
  while ((m = re.exec(text)) !== null) {
    if (m[0] === '') break;
    out.push({ text: m[1], eol: m[2] });
    if (m[2] === '') break;
  }
  return out;
}

/**
 * Idempotently maintains a marker-delimited block in a text file.
 *
 * - Block present: its lines are replaced in place (the `anchor` is ignored); an empty/blank
 *   `blockText` removes the block including both marker lines.
 * - Block absent: inserted (markers + block) at `anchor`, a no-op for an empty `blockText`.
 *   `{after}`/`{before}` match the first line containing the string / matching the regex and throw
 *   {@link HalNativeConfigError} when nothing matches.
 * - A marker id that occurs more than once is an error (naming `options.file` when given).
 * Untouched lines keep their original line terminator; inserted lines use the file's dominant one.
 */
export function upsertBlock(
  fileText: string,
  markerId: string,
  blockText: string,
  anchor: BlockAnchor,
  options: UpsertBlockOptions = {},
): string {
  if (!/^[A-Za-z0-9._-]+$/.test(markerId)) {
    throw new HalNativeConfigError(`invalid marker id ${JSON.stringify(markerId)}`);
  }
  const { open, close } = markers(markerId, options.comment ?? 'slash');
  const where = options.file ? ` in ${options.file}` : '';
  const lines = splitLines(fileText);
  const crlf = lines.filter((l) => l.eol === '\r\n').length;
  const lf = lines.filter((l) => l.eol === '\n').length;
  const eol = crlf > lf ? '\r\n' : '\n';
  const empty = blockText.trim() === '';

  const starts = lines.flatMap((l, i) => (l.text.trim() === open ? [i] : []));
  const ends = lines.flatMap((l, i) => (l.text.trim() === close ? [i] : []));
  if (starts.length > 1 || ends.length > 1) {
    throw new HalNativeConfigError(
      `marker '${open}' occurs more than once${where}; remove the duplicate blocks`,
    );
  }
  const make = (indent: string, lastEol: string): Line[] => {
    const rows = buildBlock(open, close, blockText, indent);
    return rows.map((text, i) => ({ text, eol: i === rows.length - 1 ? lastEol : eol }));
  };

  if (starts.length === 1) {
    const start = starts[0];
    const end = ends.length === 1 && ends[0] > start ? ends[0] : -1;
    if (end < 0) {
      throw new HalNativeConfigError(`marker '${open}' has no closing '${close}'${where}`);
    }
    const indent = /^\s*/.exec(lines[start].text)![0];
    lines.splice(start, end - start + 1, ...(empty ? [] : make(indent, lines[end].eol)));
    return join(lines);
  }
  if (ends.length > 0) {
    throw new HalNativeConfigError(`marker '${close}' has no opening '${open}'${where}`);
  }
  if (empty) return fileText;

  let at: number;
  if (anchor === 'start') at = 0;
  else if (anchor === 'end') at = lines.length;
  else {
    const after = 'after' in anchor;
    const pattern = after ? anchor.after : anchor.before;
    const found = lines.findIndex((l) => lineMatches(l.text, pattern));
    if (found < 0) {
      throw new HalNativeConfigError(`anchor ${String(pattern)} not found${where}; cannot insert '${markerId}'`);
    }
    at = after ? found + 1 : found;
  }
  // Inserting after an unterminated last line: terminate it, keep the new tail unterminated.
  let lastEol = eol;
  if (at === lines.length && at > 0 && lines[at - 1].eol === '') {
    lines[at - 1].eol = eol;
    lastEol = '';
  }
  lines.splice(at, 0, ...make(options.indent ?? '', lastEol));
  return join(lines);
}

function join(lines: Line[]): string {
  return lines.map((l) => l.text + l.eol).join('');
}

function buildBlock(open: string, close: string, blockText: string, indent: string): string[] {
  const body = blockText.replace(/\s+$/, '').split(/\r?\n/);
  return [open, ...body, close].map((l) => (l === '' ? l : indent + l));
}
