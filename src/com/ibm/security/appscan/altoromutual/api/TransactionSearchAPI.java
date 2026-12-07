package com.ibm.security.appscan.altoromutual.api;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONArray;
import org.apache.wink.json4j.JSONObject;

import com.ibm.security.appscan.altoromutual.model.Account;
import com.ibm.security.appscan.altoromutual.model.Transaction;
import com.ibm.security.appscan.altoromutual.model.User;
import com.ibm.security.appscan.altoromutual.util.DBUtil;
import com.ibm.security.appscan.altoromutual.util.MarkdownUtil;
import com.ibm.security.appscan.altoromutual.util.OperationsUtil;
import com.ibm.security.appscan.altoromutual.util.ServletUtil;

/**
 * Transaction search and statement download.
 * <ul>
 * <li>GET /api/transactions/search?q=&lt;text&gt; - search the caller's transactions by description</li>
 * <li>GET /api/statements/download?file=&lt;accountId&gt;-&lt;yyyy&gt;-&lt;mm&gt;.&lt;csv|pdf|txt&gt; - download one of the caller's statements</li>
 * </ul>
 * Both require the standard API Bearer token (see ApiAuthFilter).
 *
 * Settings (WEB-INF/app.properties): statements.directory, transactions.search.maxResults,
 * transactions.notes.renderMarkdown.
 */
@Path("/")
public class TransactionSearchAPI extends AltoroAPI {

	static final String DEFAULT_STATEMENTS_DIR = "/WEB-INF/statements";
	static final int DEFAULT_MAX_RESULTS = 100;
	static final int MAX_RESULTS_CEILING = 1000;
	static final int MAX_QUERY_LENGTH = 100;

	/** accountId-yyyy-mm.ext ; no path separators possible */
	private static final Pattern STATEMENT_NAME = Pattern.compile("^(\\d{1,19})-(\\d{4})-(0[1-9]|1[0-2])\\.(csv|pdf|txt)$");

	@GET
	@Path("transactions/search")
	@Produces(MediaType.APPLICATION_JSON)
	public Response searchTransactions(@QueryParam("q") String q, @Context HttpServletRequest request) {
		if (q == null || q.trim().length() == 0)
			return error(Response.Status.BAD_REQUEST, "Query parameter 'q' is required");
		q = q.trim();
		if (q.length() > MAX_QUERY_LENGTH)
			return error(Response.Status.BAD_REQUEST, "Query parameter 'q' must be at most " + MAX_QUERY_LENGTH + " characters");

		try {
			Account[] accounts = callerAccounts(request);
			if (accounts == null)
				return error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");

			Transaction[] results = DBUtil.searchTransactions(q, accounts, maxResults());
			boolean renderMarkdown = renderMarkdown();
			SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm");

			JSONArray items = new JSONArray();
			for (Transaction t : results) {
				JSONObject item = new JSONObject();
				item.put("id", t.getTransactionId());
				item.put("accountId", String.valueOf(t.getAccountId()));
				item.put("date", dateFormat.format(t.getDate()));
				item.put("type", t.getTransactionType());
				item.put("amount", t.getAmount());
				item.put("description", t.getDescription());
				item.put("notes", t.getNotes() == null ? "" : t.getNotes());
				if (renderMarkdown)
					item.put("notesHtml", MarkdownUtil.toHtml(t.getNotes()));
				items.add(item);
			}

			JSONObject body = new JSONObject();
			body.put("query", q);
			body.put("count", results.length);
			body.put("transactions", items);
			return Response.status(Response.Status.OK).entity(body.toString()).type(MediaType.APPLICATION_JSON_TYPE).build();
		} catch (Exception e) {
			return error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to search transactions");
		}
	}

	@GET
	@Path("statements/download")
	public Response downloadStatement(@QueryParam("file") String file, @Context HttpServletRequest request) {
		if (file == null || file.trim().length() == 0)
			return error(Response.Status.BAD_REQUEST, "Query parameter 'file' is required");

		Matcher matcher = STATEMENT_NAME.matcher(file.trim());
		if (!matcher.matches())
			return error(Response.Status.BAD_REQUEST, "Invalid statement name; expected <accountId>-<yyyy>-<mm>.<csv|pdf|txt>");
		String fileName = matcher.group(0);
		String extension = matcher.group(4);

		try {
			Account[] accounts = callerAccounts(request);
			if (accounts == null)
				return error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");

			long accountId = Long.parseLong(matcher.group(1));
			if (!ownsAccount(accounts, accountId))
				return error(Response.Status.NOT_FOUND, "Statement not found");

			File baseDir = statementsDirectory(request);
			if (baseDir == null)
				return error(Response.Status.INTERNAL_SERVER_ERROR, "Statements directory is not available");

			File statement = new File(baseDir, fileName).getCanonicalFile();
			// Defence in depth: the resolved file must stay inside the statements directory
			if (!statement.getPath().startsWith(baseDir.getPath() + File.separator) || !statement.isFile())
				return error(Response.Status.NOT_FOUND, "Statement not found");

			return Response.ok(statement, contentType(extension))
					.header("Content-Disposition", "attachment; filename=\"" + fileName + "\"")
					.header("X-Content-Type-Options", "nosniff")
					.build();
		} catch (NumberFormatException e) {
			return error(Response.Status.BAD_REQUEST, "Invalid account number in statement name");
		} catch (Exception e) {
			return error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to retrieve statement");
		}
	}

	// ---------- helpers ----------

	private static Account[] callerAccounts(HttpServletRequest request) throws Exception {
		User user = OperationsUtil.getUser(request);
		if (user == null)
			return null;
		Account[] accounts = user.getAccounts();
		return accounts == null ? new Account[0] : accounts;
	}

	private static boolean ownsAccount(Account[] accounts, long accountId) {
		for (Account account : accounts) {
			if (account.getAccountId() == accountId)
				return true;
		}
		return false;
	}

	private static File statementsDirectory(HttpServletRequest request) throws IOException {
		String dir = ServletUtil.getAppProperty("statements.directory").trim();
		if (dir.length() == 0)
			dir = DEFAULT_STATEMENTS_DIR;
		String realPath = request.getServletContext().getRealPath(dir);
		if (realPath == null)
			return null;
		File base = new File(realPath).getCanonicalFile();
		return base.isDirectory() ? base : null;
	}

	private static int maxResults() {
		String value = ServletUtil.getAppProperty("transactions.search.maxResults").trim();
		try {
			int parsed = Integer.parseInt(value);
			if (parsed < 1)
				return DEFAULT_MAX_RESULTS;
			return Math.min(parsed, MAX_RESULTS_CEILING);
		} catch (NumberFormatException e) {
			return DEFAULT_MAX_RESULTS;
		}
	}

	private static boolean renderMarkdown() {
		String value = ServletUtil.getAppProperty("transactions.notes.renderMarkdown").trim();
		return value.length() == 0 || Boolean.parseBoolean(value);
	}

	private static MediaType contentType(String extension) {
		if ("pdf".equals(extension))
			return new MediaType("application", "pdf");
		if ("csv".equals(extension))
			return new MediaType("text", "csv");
		return MediaType.TEXT_PLAIN_TYPE;
	}

	private static Response error(Response.Status status, String message) {
		JSONObject body = new JSONObject();
		try {
			body.put("error", message);
		} catch (Exception e) {
			// cannot happen for a String value
		}
		return Response.status(status).entity(body.toString()).type(MediaType.APPLICATION_JSON_TYPE).build();
	}
}
