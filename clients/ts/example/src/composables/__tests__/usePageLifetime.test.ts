import { describe, it, expect, vi } from 'vitest';
import { createApp, defineComponent, h } from 'vue';
import { usePageLifetime } from '../usePageLifetime';

/** Mounts a component that exposes its page lifetime; returns it with an unmount function. */
function mountPage() {
  let page!: ReturnType<typeof usePageLifetime>;
  const app = createApp(
    defineComponent({
      setup() {
        page = usePageLifetime();
        return () => h('div');
      },
    }),
  );
  app.mount(document.createElement('div'));
  return { page, unmount: () => app.unmount() };
}

/** A subscribe that resolves when told to, as a server round trip does. */
function pendingSubscribe() {
  const off = vi.fn(async () => {});
  let resolve!: () => void;
  const promise = new Promise<typeof off>((r) => {
    resolve = () => r(off);
  });
  return { off, promise, resolve };
}

describe('usePageLifetime', () => {
  it('keeps a subscription that arrives while the page is alive', async () => {
    const { page, unmount } = mountPage();
    const s = pendingSubscribe();
    const kept = page.keep(s.promise);
    s.resolve();

    expect(await kept).toBe(s.off);
    expect(s.off).not.toHaveBeenCalled();
    expect(page.isAlive()).toBe(true);
    unmount();
  });

  it('releases a subscription that arrives after the page is gone', async () => {
    // Leaving the page while it still binds: cleanup ran with nothing to release, then this arrived.
    const { page, unmount } = mountPage();
    const s = pendingSubscribe();
    const kept = page.keep(s.promise);
    unmount();
    s.resolve();

    expect(await kept).toBeNull();
    expect(s.off).toHaveBeenCalledTimes(1);
    expect(page.isAlive()).toBe(false);
  });

  it('does not throw when releasing fails because the connection is gone', async () => {
    const { page, unmount } = mountPage();
    unmount();
    const off = vi.fn(async () => {
      throw new Error('socket closed');
    });

    await expect(page.keep(Promise.resolve(off))).resolves.toBeNull();
  });

  it('a slot releases what it holds before subscribing again, and with the page', async () => {
    const { page, unmount } = mountPage();
    const slot = page.slot();
    const first = vi.fn(async () => {});
    const second = vi.fn(async () => {});
    await slot.replace(async () => first);
    await slot.replace(async () => {
      expect(first).toHaveBeenCalledTimes(1);
      return second;
    });
    expect(second).not.toHaveBeenCalled();
    unmount();
    expect(second).toHaveBeenCalledTimes(1);
  });

  it('a slot is empty after a failed subscribe or a failed release', async () => {
    const { page, unmount } = mountPage();
    const slot = page.slot();
    const off = vi.fn(async () => {
      throw new Error('connection gone');
    });
    await slot.replace(async () => off);
    await expect(slot.replace(() => Promise.reject(new Error('refused')))).rejects.toThrow('refused');
    await slot.clear();
    expect(off).toHaveBeenCalledTimes(1);
    unmount();
  });
});
