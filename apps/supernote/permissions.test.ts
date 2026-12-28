import {requestNoteAccess} from './permissions';
import config from './PluginConfig.json';

const READ = 'plugin.permission.FILE:READ';
const WRITE = 'plugin.permission.FILE:WRITE';

function host(granted: Record<string, number>, answer: number) {
  return {
    hasPermission: jest.fn(async (name: string) => granted[name] ?? 0),
    requestPermission: jest.fn(async (_name: string, _reason?: string) => answer),
  };
}

describe('note access', () => {
  it('does not ask again for what is already granted', async () => {
    const device = host({[READ]: 1, [WRITE]: 2}, 0);
    await expect(requestNoteAccess(device)).resolves.toBe(true);
    expect(device.requestPermission).not.toHaveBeenCalled();
  });

  it('asks only for what is missing', async () => {
    const device = host({[READ]: 2}, 1);
    await expect(requestNoteAccess(device)).resolves.toBe(true);
    expect(device.requestPermission).toHaveBeenCalledTimes(1);
    expect(device.requestPermission.mock.calls[0][0]).toBe(WRITE);
  });

  it.each([0, -1])('is refused when the answer is %d', async answer => {
    await expect(requestNoteAccess(host({}, answer))).resolves.toBe(false);
  });

  it('declares what it asks for, or the firmware rejects the request', async () => {
    const device = host({}, 2);
    await requestNoteAccess(device);
    expect(device.requestPermission.mock.calls.map(([name]) => name)).toEqual(
      config['uses-permissions'],
    );
  });
});
