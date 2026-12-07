package com.ibm.security.appscan.altoromutual.api;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;

import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONArray;
import org.apache.wink.json4j.JSONObject;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import com.ibm.security.appscan.altoromutual.TestSupport;

public class TransactionSearchAPITest {

	private static final String JSMITH = TestSupport.bearer("jsmith", "demo1234");
	private static final String JDOE = TestSupport.bearer("jdoe", "demo1234");

	private Path tmp;
	private File webRoot;
	private TransactionSearchAPI api;

	@BeforeMethod
	public void setUp() throws Exception {
		TestSupport.setProperties((String[]) null);
		tmp = Files.createTempDirectory("altoro-api-test");
		webRoot = new File(tmp.toFile(), "webroot");
		File statements = new File(webRoot, "WEB-INF/statements");
		assertTrue(statements.mkdirs());
		Files.write(new File(statements, "800002-2019-03.csv").toPath(),
				Arrays.asList("date,description,type,amount", "2019-03-07,Transfer to savings,Withdrawal,-400.00"),
				StandardCharsets.UTF_8);
		Files.write(new File(webRoot, "WEB-INF/web.xml").toPath(), Arrays.asList("<web-app/>"), StandardCharsets.UTF_8);
		api = new TransactionSearchAPI();
	}

	@AfterMethod(alwaysRun = true)
	public void tearDown() throws IOException {
		TestSupport.setProperties((String[]) null);
		deleteTree(tmp);
	}

	// ---------- GET /transactions/search ----------

	@Test
	public void searchRequiresQuery() {
		assertEquals(api.searchTransactions(null, TestSupport.request(JSMITH, webRoot)).getStatus(), 400);
		assertEquals(api.searchTransactions("   ", TestSupport.request(JSMITH, webRoot)).getStatus(), 400);
	}

	@Test
	public void searchRejectsOverlongQuery() {
		char[] chars = new char[TransactionSearchAPI.MAX_QUERY_LENGTH + 1];
		Arrays.fill(chars, 'a');
		assertEquals(api.searchTransactions(new String(chars), TestSupport.request(JSMITH, webRoot)).getStatus(), 400);
	}

	@Test
	public void searchReturnsCallersMatchesWithRenderedNotes() throws Exception {
		Response response = api.searchTransactions("rent", TestSupport.request(JSMITH, webRoot));
		assertEquals(response.getStatus(), 200);
		assertEquals(response.getMediaType().toString(), "application/json");

		JSONObject body = new JSONObject((String) response.getEntity());
		assertEquals(body.getString("query"), "rent");
		assertEquals(body.getInt("count"), 2);

		JSONArray rows = body.getJSONArray("transactions");
		boolean sawHeading = false;
		for (int i = 0; i < rows.length(); i++) {
			JSONObject row = rows.getJSONObject(i);
			String account = row.getString("accountId");
			assertTrue("800002".equals(account) || "800003".equals(account), account);
			assertTrue(row.getString("description").toLowerCase().contains("rent"));
			assertTrue(row.has("notes"));
			assertTrue(row.has("notesHtml"));
			if (row.getString("notesHtml").contains("<h2>Rent</h2>"))
				sawHeading = true;
		}
		assertTrue(sawHeading, "expected rendered Markdown heading");
	}

	@Test
	public void searchTrimsQuery() throws Exception {
		Response response = api.searchTransactions("  Riverside  ", TestSupport.request(JSMITH, webRoot));
		JSONObject body = new JSONObject((String) response.getEntity());
		assertEquals(body.getString("query"), "Riverside");
		assertEquals(body.getInt("count"), 1);
	}

	@Test
	public void searchIsScopedToCaller() throws Exception {
		assertEquals(count(api.searchTransactions("beanbox", TestSupport.request(JSMITH, webRoot))), 0);
		assertEquals(count(api.searchTransactions("beanbox", TestSupport.request(JDOE, webRoot))), 6);
	}

	@Test
	public void searchTreatsInjectionAndWildcardsLiterally() throws Exception {
		assertEquals(count(api.searchTransactions("%", TestSupport.request(JSMITH, webRoot))), 0);
		assertEquals(count(api.searchTransactions("' OR '1'='1", TestSupport.request(JSMITH, webRoot))), 0);
	}

	@Test
	public void searchHonoursMaxResultsSetting() throws Exception {
		TestSupport.setProperties("transactions.search.maxResults", "1");
		assertEquals(count(api.searchTransactions("transfer", TestSupport.request(JSMITH, webRoot))), 1);
	}

	@Test
	public void searchIgnoresInvalidMaxResultsSetting() throws Exception {
		TestSupport.setProperties("transactions.search.maxResults", "lots");
		assertEquals(count(api.searchTransactions("rent", TestSupport.request(JSMITH, webRoot))), 2);
	}

	@Test
	public void searchOmitsNotesHtmlWhenRenderingDisabled() throws Exception {
		TestSupport.setProperties("transactions.notes.renderMarkdown", "false");
		Response response = api.searchTransactions("riverside", TestSupport.request(JSMITH, webRoot));
		JSONObject row = new JSONObject((String) response.getEntity()).getJSONArray("transactions").getJSONObject(0);
		assertFalse(row.has("notesHtml"));
		assertTrue(row.getString("notes").startsWith("## Rent"));
	}

	// ---------- GET /statements/download ----------

	@Test
	public void downloadReturnsOwnStatement() {
		Response response = api.downloadStatement("800002-2019-03.csv", TestSupport.request(JSMITH, webRoot));
		assertEquals(response.getStatus(), 200);
		assertEquals(response.getMediaType().toString(), "text/csv");
		assertEquals(response.getHeaderString("Content-Disposition"), "attachment; filename=\"800002-2019-03.csv\"");
		assertEquals(response.getHeaderString("X-Content-Type-Options"), "nosniff");
		assertTrue(response.getEntity() instanceof File);
		assertEquals(((File) response.getEntity()).getName(), "800002-2019-03.csv");
	}

	@Test
	public void downloadRequiresFileParameter() {
		assertEquals(api.downloadStatement(null, TestSupport.request(JSMITH, webRoot)).getStatus(), 400);
		assertEquals(api.downloadStatement(" ", TestSupport.request(JSMITH, webRoot)).getStatus(), 400);
	}

	@Test
	public void downloadRejectsPathTraversalNames() {
		String[] names = { "../web.xml", "..%2Fweb.xml", "/etc/passwd", "800002-2019-03.csv/../../web.xml",
				"..\\web.xml", "800002-2019-03.csv\u0000.txt" };
		for (String name : names)
			assertEquals(api.downloadStatement(name, TestSupport.request(JSMITH, webRoot)).getStatus(), 400, name);
	}

	@Test
	public void downloadRejectsUnsupportedNames() {
		String[] names = { "800002-2019-03.exe", "800002-2019-13.csv", "statement.csv", "800002-19-03.csv" };
		for (String name : names)
			assertEquals(api.downloadStatement(name, TestSupport.request(JSMITH, webRoot)).getStatus(), 400, name);
	}

	@Test
	public void downloadHidesOtherUsersStatements() {
		assertEquals(api.downloadStatement("800002-2019-03.csv", TestSupport.request(JDOE, webRoot)).getStatus(), 404);
	}

	@Test
	public void downloadReturns404ForMissingStatement() {
		assertEquals(api.downloadStatement("800002-2020-01.csv", TestSupport.request(JSMITH, webRoot)).getStatus(), 404);
	}

	@Test
	public void downloadReturns500WhenDirectoryMissing() throws Exception {
		File emptyRoot = new File(tmp.toFile(), "empty");
		assertTrue(emptyRoot.mkdirs());
		assertEquals(api.downloadStatement("800002-2019-03.csv", TestSupport.request(JSMITH, emptyRoot)).getStatus(), 500);
	}

	@Test
	public void downloadUsesConfiguredDirectory() throws Exception {
		File custom = new File(webRoot, "custom");
		assertTrue(custom.mkdirs());
		Files.write(new File(custom, "800003-2019-03.csv").toPath(), Arrays.asList("x"), StandardCharsets.UTF_8);
		TestSupport.setProperties("statements.directory", "/custom");
		assertEquals(api.downloadStatement("800003-2019-03.csv", TestSupport.request(JSMITH, webRoot)).getStatus(), 200);
		assertEquals(api.downloadStatement("800002-2019-03.csv", TestSupport.request(JSMITH, webRoot)).getStatus(), 404);
	}

	private static int count(Response response) throws Exception {
		assertEquals(response.getStatus(), 200);
		return new JSONObject((String) response.getEntity()).getInt("count");
	}

	/** Removes the per-test temp directory created in setUp (never anything outside it). */
	private static void deleteTree(Path root) throws IOException {
		if (root == null || !Files.exists(root))
			return;
		Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
				Files.delete(dir);
				return FileVisitResult.CONTINUE;
			}
		});
	}
}
