package com.ibm.security.appscan.altoromutual.util;

import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * Renders transaction notes (CommonMark) to HTML.
 * Raw HTML in the source is escaped and link/image URLs are sanitized
 * (only http, https, mailto and data schemes are kept), so the output is safe to embed in a page.
 */
public final class MarkdownUtil {

	private static final Parser PARSER = Parser.builder().build();

	private static final HtmlRenderer RENDERER = HtmlRenderer.builder()
			.escapeHtml(true)
			.sanitizeUrls(true)
			.softbreak("<br />\n")
			.build();

	private MarkdownUtil() {
	}

	/**
	 * @param markdown CommonMark text, may be null
	 * @return rendered HTML, or an empty string for null/empty input
	 */
	public static String toHtml(String markdown) {
		if (markdown == null || markdown.length() == 0)
			return "";
		Node document = PARSER.parse(markdown);
		return RENDERER.render(document);
	}
}
