import { Plugin } from 'obsidian';
import { installWebLinkClickInterceptor } from './clicks';
import { pageTextWithWebLinks, type SupernoteLinkFields } from './links';

const SUPERNOTE_PLUGIN_ID = 'supernote';
const RECONNECT_INTERVAL_MS = 10_000;

interface PageTextContext {
	text: string;
	links?: SupernoteLinkFields[];
}

interface SupernotePluginApi {
	registerPageTextProcessor?: (processor: (ctx: PageTextContext) => Promise<string | null | undefined>) => () => void;
}

export default class SupernoteWebLinksPlugin extends Plugin {
	private connectedPlugin: SupernotePluginApi | null = null;
	private unregisterProcessor: (() => void) | null = null;

	override async onload() {
		this.watchWindow(window);
		this.registerEvent(this.app.workspace.on('window-open', (_workspaceWindow, win) => this.watchWindow(win)));

		this.app.workspace.onLayoutReady(() => this.connectToSupernotePlugin());
		// The Supernote plugin can be enabled, disabled or updated after this
		// one loads, which replaces its instance. Reconnect when that happens.
		this.registerInterval(window.setInterval(() => this.connectToSupernotePlugin(), RECONNECT_INTERVAL_MS));
	}

	override onunload() {
		this.disconnectFromSupernotePlugin();
	}

	private watchWindow(win: Window) {
		this.register(installWebLinkClickInterceptor(win, (url) => win.open(url, '_blank')));
	}

	// Adds a page's web links to the markdown the Supernote plugin generates,
	// through the page-text processor hook it offers companion plugins.
	private connectToSupernotePlugin() {
		const plugins = (this.app as unknown as { plugins?: { plugins?: Record<string, unknown> } }).plugins?.plugins;
		const supernote = (plugins?.[SUPERNOTE_PLUGIN_ID] ?? null) as SupernotePluginApi | null;
		if (supernote === this.connectedPlugin) return;

		this.disconnectFromSupernotePlugin();
		if (typeof supernote?.registerPageTextProcessor !== 'function') return;

		this.unregisterProcessor = supernote.registerPageTextProcessor(async (ctx) =>
			pageTextWithWebLinks(ctx.text ?? '', ctx.links ?? []),
		);
		this.connectedPlugin = supernote;
	}

	private disconnectFromSupernotePlugin() {
		try {
			this.unregisterProcessor?.();
		} catch {
			// The other plugin may already be unloaded.
		}
		this.unregisterProcessor = null;
		this.connectedPlugin = null;
	}
}
