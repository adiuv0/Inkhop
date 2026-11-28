import { webLinkFromSupernoteLink } from './links';

// The Supernote plugin's viewer dispatches a non-bubbling `link-click`
// CustomEvent on its <supernote-viewer> element for any link it cannot
// resolve to a page of the same note, and its own listener on that element
// then looks for a matching .note file. A capture-phase listener on the
// window runs before that listener, so a web link can be opened here and the
// "Linked note not found" notice never shown. Links to notes pass through.
export const LINK_CLICK_EVENT = 'link-click';

export function interceptWebLinkClick(event: Event, openUrl: (url: string) => void): boolean {
	const detail = (event as CustomEvent<{ link?: unknown } | undefined>).detail;
	const webLink = webLinkFromSupernoteLink(detail?.link as Parameters<typeof webLinkFromSupernoteLink>[0]);
	if (!webLink) return false;
	event.stopImmediatePropagation();
	event.preventDefault();
	openUrl(webLink.url);
	return true;
}

/** Installs the interceptor on a window and returns a function that removes it. */
export function installWebLinkClickInterceptor(win: Window, openUrl: (url: string) => void): () => void {
	const listener = (event: Event) => {
		interceptWebLinkClick(event, openUrl);
	};
	win.addEventListener(LINK_CLICK_EVENT, listener, { capture: true });
	return () => win.removeEventListener(LINK_CLICK_EVENT, listener, { capture: true });
}
