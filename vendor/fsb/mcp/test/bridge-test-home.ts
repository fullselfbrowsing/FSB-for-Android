import { mkdtempSync, rmSync } from 'node:fs';
import { syncBuiltinESMExports } from 'node:module';
import os from 'node:os';
import { join } from 'node:path';

const inherited = process.env.FSB_TEST_PAIRING_DIRECTORY;
const directory = inherited ?? mkdtempSync(join(os.tmpdir(), 'fsb-bridge-test-'));
os.homedir = () => directory;
syncBuiltinESMExports();

if (!inherited) {
  process.env.FSB_TEST_PAIRING_DIRECTORY = directory;
  process.once('exit', () => rmSync(directory, { recursive: true, force: true }));
}
