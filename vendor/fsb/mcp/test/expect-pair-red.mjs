import { spawn } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const mcpRoot = join(dirname(fileURLToPath(import.meta.url)), '..');
const home = mkdtempSync(join(tmpdir(), 'fsb-pair-red-'));
const child = spawn(
  process.execPath,
  ['--import', 'tsx', '--test', 'test/pair-qr.test.ts', 'test/lan-listener.test.ts'],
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

child.on('close', (code) => {
  const failed = code !== 0;
  const missingPair = output.includes('Cannot find module') && output.includes('pair-qr');
  const missingLan = output.includes('Cannot find module') && output.includes('lan-listener');
  const syntax = output.includes('SyntaxError');
  if (failed && missingPair && missingLan && !syntax) {
    process.exit(0);
  }
  process.stderr.write(output);
  process.exit(code === 0 ? 1 : (code ?? 1));
});
