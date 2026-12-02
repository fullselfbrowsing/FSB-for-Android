import { spawn } from 'node:child_process';
import { mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const mcpRoot = join(dirname(fileURLToPath(import.meta.url)), '..');
const home = mkdtempSync(join(tmpdir(), 'fsb-device-red-'));
const child = spawn(
  process.execPath,
  ['--import', 'tsx', '--test', 'test/device-socket.test.ts'],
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
  const phrase = output.includes('device origin accepted');
  const syntax = output.includes('SyntaxError');
  const missing = output.includes('Cannot find module');
  if (failed && phrase && !syntax && !missing) {
    process.exit(0);
  }
  process.stderr.write(output);
  process.exit(code === 0 ? 1 : (code ?? 1));
});
