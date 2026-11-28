// @vitest-environment node
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { SupernoteX } from 'supernote-typescript';
import { describe, expect, it } from 'vitest';
import {
	collectWebLinks,
	decodeBase64Utf8,
	formatMarkdownLink,
	pageTextWithWebLinks,
	webLinkFromSupernoteLink,
} from '../src/links';

const SENTINEL_URL = 'https://example.com/LinkBridge-Sentinel?case=AbC%20Def&punct=%2B%26%3D#Exact-Fragment';

function base64(text: string): string {
	return Buffer.from(text, 'utf8').toString('base64');
}

function loadFixtureLinks() {
	const path = fileURLToPath(new URL('../../../fixtures/supernote/linkbridge-url-sentinel.note', import.meta.url));
	const sn = new SupernoteX(new Uint8Array(readFileSync(path)));
	return Object.values(sn.links).flat();
}

describe('web links in a real Nomad note', () => {
	it('recovers the exact URL the stock parser leaves in LINKFILE', () => {
		const links = loadFixtureLinks();
		expect(links).toHaveLength(1);
		// The stock parser turns the URL into a note-style name...
		expect(links[0].text).not.toBe(SENTINEL_URL);
		// ...but the raw value still holds it byte for byte.
		expect(webLinkFromSupernoteLink(links[0])).toEqual({ url: SENTINEL_URL, label: SENTINEL_URL });
	});

	it('adds the link to the page markdown', () => {
		expect(pageTextWithWebLinks('Page notes', loadFixtureLinks())).toBe(
			`Page notes\n\n- [${SENTINEL_URL}](${SENTINEL_URL})\n`,
		);
	});
});

describe('webLinkFromSupernoteLink', () => {
	it('uses the label shown on the page', () => {
		expect(
			webLinkFromSupernoteLink({ LINKFILE: base64('https://example.com/a'), SHOWTEXT: base64('Café  article') }),
		).toEqual({ url: 'https://example.com/a', label: 'Café article' });
	});

	it('ignores links to other notes and malformed values', () => {
		expect(webLinkFromSupernoteLink({ LINKFILE: base64('/storage/emulated/0/Note/Other.note') })).toBeNull();
		expect(webLinkFromSupernoteLink({ LINKFILE: 'not base64!' })).toBeNull();
		expect(webLinkFromSupernoteLink({ LINKFILE: '' })).toBeNull();
		expect(webLinkFromSupernoteLink({ LINKFILE: base64('javascript:alert(1)') })).toBeNull();
		expect(webLinkFromSupernoteLink(undefined)).toBeNull();
	});

	it('rejects bytes that are not UTF-8', () => {
		expect(decodeBase64Utf8(Buffer.from([0xff, 0xfe]).toString('base64'))).toBeNull();
	});
});

describe('markdown output', () => {
	it('escapes label characters and keeps awkward URLs intact', () => {
		expect(formatMarkdownLink({ url: 'https://example.com/a_(b)', label: 'A [draft] *note*' })).toBe(
			'[A \\[draft\\] \\*note\\*](<https://example.com/a_(b)>)',
		);
	});

	it('lists each URL once and leaves pages without web links unchanged', () => {
		const link = { LINKFILE: base64('https://example.com/a') };
		expect(collectWebLinks([link, link])).toHaveLength(1);
		expect(pageTextWithWebLinks('', [link])).toBe('- [https://example.com/a](https://example.com/a)\n');
		expect(pageTextWithWebLinks('text', [{ LINKFILE: base64('/storage/Note/x.note') }])).toBeNull();
	});
});
