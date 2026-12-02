import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import {
  fidelityFor,
  fixtureRow,
  measureFixture,
  renderMeasurements,
} from './harness.mjs';

const spikeDir = dirname(fileURLToPath(import.meta.url));

export function outputRoot(env = process.env) {
  return env.SPIKE_ROOT || spikeDir;
}

function readFlag(argv, name) {
  const index = argv.indexOf(name);
  if (index === -1 || index + 1 >= argv.length) return undefined;
  return argv[index + 1];
}

function loadFixture(name) {
  const path = join(spikeDir, 'fixtures', `${name}.json`);
  return JSON.parse(readFileSync(path, 'utf8'));
}

function writeDocument(root, name, document) {
  const dir = join(root, 'serialized');
  mkdirSync(dir, { recursive: true });
  writeFileSync(join(dir, `${name}.a11y.json`), `${JSON.stringify(document, null, 2)}\n`);
}

function measureNamed(name) {
  const fixture = loadFixture(name);
  const { document, elapsedMs } = measureFixture(fixture);
  return { name, document, elapsedMs };
}

export function run(argv = process.argv, env = process.env) {
  const requested = readFlag(argv, '--fixture') || 'views';
  if (requested !== 'views') {
    process.stderr.write(`unknown fixture: ${requested}\n`);
    return 1;
  }
  if (env.SPIKE_SKIP_ADB === '1') {
    // Accepted. Device rows are not part of this slice.
  }
  const root = outputRoot(env);
  const measured = measureNamed('views');
  writeDocument(root, measured.name, measured.document);
  const row = fixtureRow({
    framework: 'Views',
    document: measured.document,
    elapsedMs: measured.elapsedMs,
    fidelity: fidelityFor(measured.document.nodes),
    refStability: 'n/a-single-snapshot',
  });
  writeFileSync(join(root, 'MEASUREMENTS.md'), renderMeasurements([row]));
  return 0;
}

function isDirectRun() {
  const entry = process.argv[1];
  if (!entry) return false;
  return import.meta.url === pathToFileURL(resolve(entry)).href;
}

if (isDirectRun()) {
  process.exit(run(process.argv, process.env));
}
