package com.ibm.security.appscan.altoromutual.util;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

import org.testng.annotations.Test;

public class MarkdownUtilTest {

	@Test
	public void nullAndEmptyRenderToEmptyString() {
		assertEquals(MarkdownUtil.toHtml(null), "");
		assertEquals(MarkdownUtil.toHtml(""), "");
	}

	@Test
	public void rendersCommonMarkFormatting() {
		String html = MarkdownUtil.toHtml("## Rent\n- Landlord: *Riverside Apartments*\n- Period: **March**");
		assertTrue(html.contains("<h2>Rent</h2>"), html);
		assertTrue(html.contains("<em>Riverside Apartments</em>"), html);
		assertTrue(html.contains("<strong>March</strong>"), html);
		assertTrue(html.contains("<li>"), html);
	}

	@Test
	public void rendersInlineCode() {
		assertTrue(MarkdownUtil.toHtml("ref `TRF-0400`").contains("<code>TRF-0400</code>"));
	}

	@Test
	public void escapesRawHtmlBlocks() {
		String html = MarkdownUtil.toHtml("<script>alert(1)</script>");
		assertFalse(html.contains("<script>"), html);
		assertTrue(html.contains("&lt;script&gt;"), html);
	}

	@Test
	public void escapesInlineHtml() {
		String html = MarkdownUtil.toHtml("hello <img src=x onerror=alert(1)> world");
		assertFalse(html.contains("<img"), html);
		assertTrue(html.contains("&lt;img"), html);
	}

	@Test
	public void dropsJavascriptLinks() {
		String html = MarkdownUtil.toHtml("[click](javascript:alert(1))");
		assertFalse(html.toLowerCase().contains("javascript:"), html);
		assertTrue(html.contains("href=\"\""), html);
	}

	@Test
	public void keepsHttpsLinks() {
		String html = MarkdownUtil.toHtml("[docs](https://example.com/a)");
		assertTrue(html.contains("href=\"https://example.com/a\""), html);
	}

	@Test
	public void rendersSoftBreaksAsBr() {
		assertTrue(MarkdownUtil.toHtml("line one\nline two").contains("<br />"));
	}
}
