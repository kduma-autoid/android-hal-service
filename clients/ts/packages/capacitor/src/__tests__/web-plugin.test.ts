import { describe, expect, it } from 'vitest';
import { HalClientWeb, WEB_UNAVAILABLE_MESSAGE } from '../web.js';

describe('HalClientWeb', () => {
  const web = new HalClientWeb();
  const methods = [
    'closeAll', 'createClient', 'closeClient', 'connect', 'disconnect', 'getConnectionState', 'requestToken',
    'setToken', 'execute', 'cancel', 'subscribe', 'unsubscribe', 'authRequirement',
  ] as const;

  it.each(methods)('%s rejects with a clear UNAVAILABLE error', async (method) => {
    const error = (await (web[method] as () => Promise<unknown>)().catch((e: unknown) => e)) as Error & { code?: string };
    expect(error).toBeInstanceOf(Error);
    expect(error.code).toBe('UNAVAILABLE');
    expect(error.message).toBe(WEB_UNAVAILABLE_MESSAGE);
    expect(error.message).toContain('createCapacitorHalClient');
  });

  it('addListener rejects too', async () => {
    await expect(web.addListener('halEvent', () => undefined)).rejects.toMatchObject({ code: 'UNAVAILABLE' });
  });
});
