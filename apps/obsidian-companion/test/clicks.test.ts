import { afterEach, describe, expect, it, vi } from 'vitest';
import { installWebLinkClickInterceptor, LINK_CLICK_EVENT } from '../src/clicks';

function base64(text: string): string {
	return Buffer.from(text, 'utf8').toString('base64');
}

// Mirrors how the Supernote plugin's viewer reports a click: a non-bubbling
// event on the viewer element, with its own listener on that element.
function clickLink(linkFile: string) {
	const viewer = document.createElement('supernote-viewer');
	document.body.appendChild(viewer);
	const stockHandler = vi.fn();
	viewer.addEventListener(LINK_CLICK_EVENT, stockHandler);
	viewer.dispatchEvent(new CustomEvent(LINK_CLICK_EVENT, { detail: { link: { LINKFILE: linkFile } } }));
	viewer.remove();
	return stockHandler;
}

let uninstall: (() => void) | null = null;
afterEach(() => {
	uninstall?.();
	uninstall = null;
});

describe('link-click interception', () => {
	it('opens web links before the stock handler runs', () => {
		const openUrl = vi.fn();
		uninstall = installWebLinkClickInterceptor(window, openUrl);

		const stockHandler = clickLink(base64('https://example.com/article?x=1#y'));

		expect(openUrl).toHaveBeenCalledWith('https://example.com/article?x=1#y');
		expect(stockHandler).not.toHaveBeenCalled();
	});

	it('leaves links to other notes to the stock handler', () => {
		const openUrl = vi.fn();
		uninstall = installWebLinkClickInterceptor(window, openUrl);

		const stockHandler = clickLink(base64('/storage/emulated/0/Note/Other.note'));

		expect(openUrl).not.toHaveBeenCalled();
		expect(stockHandler).toHaveBeenCalledTimes(1);
	});

	it('stops intercepting once removed', () => {
		const openUrl = vi.fn();
		installWebLinkClickInterceptor(window, openUrl)();

		const stockHandler = clickLink(base64('https://example.com/'));

		expect(openUrl).not.toHaveBeenCalled();
		expect(stockHandler).toHaveBeenCalledTimes(1);
	});
});
