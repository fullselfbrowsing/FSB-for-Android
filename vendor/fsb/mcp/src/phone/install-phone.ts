import { spawn } from 'node:child_process';
import { mkdir, writeFile } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { issuePairingToken, renderTerminal, type PairingPayload } from './pair-qr.js';

export type AdbRunner = (args: string[]) => Promise<string>;

export interface InstallPhoneInput {
  serial?: string;
  apk?: string;
  adb?: AdbRunner;
  now?: number;
  stdout?: (chunk: string) => void;
  stderr?: (chunk: string) => void;
  gapPath?: string;
  issue?: () => PairingPayload;
  render?: (payload: PairingPayload) => Promise<string>;
  nativeHost?: () => void;
}

const here = dirname(fileURLToPath(import.meta.url));
const defaultGap = resolve(here, '../../../../../android/DEVICE-GAP.md');
const defaultApk = 'android/app/build/outputs/apk/debug/app-debug.apk';

export function installPhoneHelp(): string {
  return [
    'fsb-mcp-server install --phone [--serial <id>] [--apk <path>]',
    'Install the phone APK with adb on PATH, reverse tcp:7225, and print a 60-second QR.',
    'Open App info and tap Allow restricted settings. Restricted Settings still requires that tap.',
  ].join('\n');
}

export async function installPhone(input: InstallPhoneInput = {}): Promise<number> {
  const adb = input.adb ?? defaultAdb;
  const stdout = input.stdout ?? ((chunk: string) => { process.stdout.write(chunk); });
  const stderr = input.stderr ?? ((chunk: string) => { process.stderr.write(chunk); });
  const listing = await adb(['devices']);
  const devices = parseDevices(listing);
  if (devices.length === 0) {
    await writeGap(input.gapPath ?? defaultGap, 'adb devices listed no emulator or device in state device');
    return 0;
  }
  if (!input.serial && devices.length > 1) {
    stderr(`More than one device. Pass --serial.\n${devices.join('\n')}\n`);
    return 2;
  }
  if (input.serial && !devices.includes(input.serial)) {
    stderr(`ADB device ${input.serial} is unavailable or unauthorized.\n`);
    return 2;
  }
  const serial = input.serial ?? devices[0];
  const apk = input.apk ?? defaultApk;
  stdout(`Using serial ${serial}\n`);
  await adb(['-s', serial, 'install', '-r', apk]);
  await adb(['-s', serial, 'reverse', 'tcp:7225', 'tcp:7225']);
  const payload = input.issue
    ? input.issue()
    : issuePairingToken({ now: input.now ?? Date.now(), dial: 'ws://127.0.0.1:7225' });
  const qr = input.render ? await input.render(payload) : await renderTerminal(payload);
  stdout('FSB device pairing. This code expires in 60 seconds and works once. purpose fsb-device-pair\n');
  stdout(qr.endsWith('\n') ? qr : `${qr}\n`);
  stdout('Open App info and tap Allow restricted settings. Restricted Settings still requires that tap.\n');
  return 0;
}

export function parseDevices(listing: string): string[] {
  return listing.split(/\r?\n/).flatMap((line) => {
    const match = line.match(/^(\S+)\s+device$/);
    return match ? [match[1]] : [];
  });
}

async function writeGap(gapPath: string, reason: string): Promise<void> {
  await mkdir(dirname(gapPath), { recursive: true });
  const text = [
    '# Device gap',
    '',
    reason,
    '',
    'The cross-app sequence is launcher, then a messaging app, then calendar.',
    'status: not-run',
    'The demo was not run.',
    '',
  ].join('\n');
  await writeFile(gapPath, text);
}

function defaultAdb(args: string[]): Promise<string> {
  return new Promise((resolvePromise, reject) => {
    const child = spawn('adb', args, { stdio: ['ignore', 'pipe', 'pipe'] });
    let stdout = '';
    let stderr = '';
    child.stdout.on('data', (chunk) => { stdout += String(chunk); });
    child.stderr.on('data', (chunk) => { stderr += String(chunk); });
    child.on('error', reject);
    child.on('close', (code) => {
      if (code === 0) resolvePromise(stdout);
      else reject(new Error(stderr || `adb exited ${code}`));
    });
  });
}
