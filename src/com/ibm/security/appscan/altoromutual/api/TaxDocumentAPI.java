package com.ibm.security.appscan.altoromutual.api;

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
import com.ibm.security.appscan.altoromutual.model.User;

/**
 * Internal Service 9: Tax Documents Metadata API (1099-DIV, 1099-B, 5498).
 * <ul>
 * <li>GET /api/internal/tax-documents?year=&lt;optional&gt;</li>
 * </ul>
 */
@Path("/internal/tax-documents")
public class TaxDocumentAPI extends AltoroAPI {

	private static final int[] TAX_YEARS = new int[] { 2025, 2024 };
	private static final String[] FORM_TYPES = new String[] { "1099-DIV", "1099-B" };

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public Response listTaxDocuments(@QueryParam("year") Integer year, @Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		try {
			Account[] accounts = InternalApiSupport.resolveAccounts(user);
			JSONArray docs = new JSONArray();
			for (Account account : accounts) {
				for (int y : TAX_YEARS) {
					if (year != null && year.intValue() != y) {
						continue;
					}
					for (String formType : FORM_TYPES) {
						JSONObject doc = new JSONObject();
						doc.put("documentId", formType + "-" + account.getAccountId() + "-" + y);
						doc.put("accountId", String.valueOf(account.getAccountId()));
						doc.put("formType", formType);
						doc.put("taxYear", y);
						doc.put("status", "AVAILABLE");
						docs.add(doc);
					}
				}
			}
			JSONObject body = new JSONObject();
			body.put("count", docs.length());
			body.put("documents", docs);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to retrieve tax documents");
		}
	}
}
