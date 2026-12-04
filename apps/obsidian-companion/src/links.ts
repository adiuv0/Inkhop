// Pure helpers for recognizing native Supernote web links. Kept free of any
// 'obsidian' import so they can be unit tested outside Obsidian.

/** The fields of supernote-typescript's ILink that this plugin reads. */
export interface SupernoteLinkFields {
	LINKTYPE?: string;
	/** Base64. For a web link this is the exact URL; for a note link, a device path. */
	LINKFILE?: string;
	/** Base64 label shown on the page. */
	SHOWTEXT?: string;
}

export interface WebLink {
	url: string;
	label: string;
}

function isWebUrl(value: string): boolean {
	return /^https?:\/\/\S+$/i.test(value);
}

/** Decodes base64 holding UTF-8 text, or returns null when it isn't valid. */
export function decodeBase64Utf8(value: string | undefined): string | null {
	if (!value) return null;
	try {
		const binary = atob(value);
		const bytes = Uint8Array.from(binary, (char) => char.charCodeAt(0));
		return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
	} catch {
		return null;
	}
}

/**
 * Returns the web link a Supernote link points to, or null for anything
 * else (links to other notes, malformed values). The stock parser rewrites
 * ILink.text into a note-style name, so the URL is read from LINKFILE, which
 * it leaves exactly as stored.
 */
export function webLinkFromSupernoteLink(link: SupernoteLinkFields | null | undefined): WebLink | null {
	if (!link) return null;
	const url = decodeBase64Utf8(link.LINKFILE)?.trim();
	if (!url || !isWebUrl(url)) return null;
	const label = decodeBase64Utf8(link.SHOWTEXT)?.replace(/\s+/g, ' ').trim();
	return { url, label: label || url };
}

function escapeLinkText(text: string): string {
	return text.replace(/([\\[\]*_`<>|])/g, '\\$1');
}

/** Formats a markdown link that keeps the URL byte-for-byte. */
export function formatMarkdownLink(link: WebLink): string {
	// Angle brackets let a destination contain spaces and parentheses
	// without percent-encoding it; only < and > themselves need escaping.
	const destination = /[\s()<>]/.test(link.url)
		? `<${link.url.replace(/[<>]/g, (c) => encodeURIComponent(c))}>`
		: link.url;
	return `[${escapeLinkText(link.label)}](${destination})`;
}

/** The web links among a page's Supernote links, in order, without repeats. */
export function collectWebLinks(links: readonly SupernoteLinkFields[]): WebLink[] {
	const seen = new Set<string>();
	const result: WebLink[] = [];
	for (const link of links) {
		const webLink = webLinkFromSupernoteLink(link);
		if (!webLink || seen.has(webLink.url)) continue;
		seen.add(webLink.url);
		result.push(webLink);
	}
	return result;
}

/**
 * A page's markdown text with its web links appended as a list, or null to
 * leave the page unchanged when it has none.
 */
export function pageTextWithWebLinks(text: string, links: readonly SupernoteLinkFields[]): string | null {
	const webLinks = collectWebLinks(links);
	if (webLinks.length === 0) return null;
	const list = webLinks.map((link) => `- ${formatMarkdownLink(link)}`).join('\n');
	const existing = text.trimEnd();
	return existing.length > 0 ? `${existing}\n\n${list}\n` : `${list}\n`;
}
