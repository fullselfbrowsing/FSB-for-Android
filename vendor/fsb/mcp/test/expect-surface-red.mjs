import { spawn } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const mcpRoot = join(dirname(fileURLToPath(import.meta.url)), '..');
const home = mkdtempSync(join(tmpdir(), 'fsb-surface-red-'));
const child = spawn(
  process.execPath,
  [
    '--import', 'tsx', '--test',
    'test/phone-surface.test.ts',
    'test/defects.test.ts',
    'test/queue-ownership.test.ts',
  ],
  {
    cwd: mcpRoot,
    env: { ...process.env, HOME: home },
    stdio: ['ignore', 'pipe', 'pipe'],
  },
);

let output = '';
child.stdout.setEncoding('utf8');
child.stderr.setEncoding('utf8');
child.stdout.on('data', (chunk) => {
  output += chunk;
});
child.stderr.on('data', (chunk) => {
  output += chunk;
});

function missing(name) {
  return output.includes('Cannot find module') && output.includes(name);
}

child.on('close', (code) => {
  const failed = code !== 0;
  const syntax = output.includes('SyntaxError');
  if (failed && missing('tool-surface') && missing('ref-selector') && missing('ownership-cap') && !syntax) {
    process.exit(0);
  }
  process.stderr.write(output);
  process.exit(code === 0 ? 1 : (code ?? 1));
});
