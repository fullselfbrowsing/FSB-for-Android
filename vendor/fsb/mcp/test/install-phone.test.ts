import assert from 'node:assert/strict';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { describe, test } from 'node:test';
import { installPhone, installPhoneHelp } from '../src/phone/install-phone.js';

describe('install --phone', () => {
  test('zero devices writes a gap and exits 0', async () => {
    const dir = await mkdtemp(path.join(tmpdir(), 'fsb-gap-'));
    const gap = path.join(dir, 'DEVICE-GAP.md');
    const calls: string[][] = [];
    const code = await installPhone({
      adb: async (args) => {
        calls.push(args);
        return 'List of devices attached\n';
      },
      gapPath: gap,
      stdout: () => {},
      stderr: () => {},
    });
    assert.equal(code, 0);
    const text = await readFile(gap, 'utf8');
    assert.equal(text.includes('launcher'), true);
    assert.equal(text.includes('messaging'), true);
    assert.equal(text.includes('calendar'), true);
    assert.equal(calls.some((args) => args.includes('install')), false);
    await rm(dir, { recursive: true, force: true });
  });

  test('two devices and no serial exits 2 without install', async () => {
    const calls: string[][] = [];
    const code = await installPhone({
      adb: async (args) => {
        calls.push(args);
        return 'List of devices attached\nemulator-5554\tdevice\nABC123\tdevice\n';
      },
      stdout: () => {},
      stderr: () => {},
    });
    assert.equal(code, 2);
    assert.equal(calls.some((args) => args.includes('install')), false);
  });

  test('an explicit serial must be authorized before install', async () => {
    const calls: string[][] = [];
    const code = await installPhone({
      serial: 'unavailable',
      adb: async (args) => {
        calls.push(args);
        return 'List of devices attached\nunavailable\tunauthorized\nemulator-5554\tdevice\n';
      },
      stdout: () => {},
      stderr: () => {},
    });
    assert.equal(code, 2);
    assert.deepEqual(calls, [['devices']]);
  });

  test('one device installs, reverses tcp:7225, and does not log the token', async () => {
    const calls: string[][] = [];
    let out = '';
    let err = '';
    let nativeHost = 0;
    const code = await installPhone({
      adb: async (args) => {
        calls.push(args);
        return 'List of devices attached\nemulator-5554\tdevice\n';
      },
      apk: 'android/app/build/outputs/apk/debug/app-debug.apk',
      issue: () => ({
        v: 1,
        purpose: 'fsb-device-pair',
        token: 'token-should-stay-hidden',
        exp: 1,
        dial: 'ws://127.0.0.1:7225',
      }),
      render: async () => 'QR\n',
      stdout: (chunk) => { out += chunk; },
      stderr: (chunk) => { err += chunk; },
      nativeHost: () => { nativeHost += 1; },
    });
    assert.equal(code, 0);
    assert.equal(calls.some((args) => args.includes('-s') && args.includes('emulator-5554') && args.includes('install') && args.includes('-r')), true);
    assert.equal(calls.some((args) => args.join(' ').includes('reverse tcp:7225 tcp:7225')), true);
    assert.equal(out.includes('fsb-device-pair'), true);
    assert.equal(out.includes('token-should-stay-hidden'), false);
    assert.equal(err.includes('token-should-stay-hidden'), false);
    assert.equal(nativeHost, 0);
  });

  test('help does not say ADB skips Restricted Settings', () => {
    const help = installPhoneHelp();
    assert.equal(help.includes('ADB skips Restricted Settings'), false);
    assert.equal(help.toLowerCase().includes('adb pair'), false);
    assert.equal(help.toLowerCase().includes('wireless debugging'), false);
    assert.equal(help.includes('Restricted Settings'), true);
  });
});
