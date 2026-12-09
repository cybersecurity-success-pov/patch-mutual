package com.ibm.security.appscan.altoromutual.api;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONArray;
import org.apache.wink.json4j.JSONObject;

import com.ibm.security.appscan.altoromutual.model.Account;
import com.ibm.security.appscan.altoromutual.model.User;

/**
 * Internal Service 3: Portfolio Summary API.
 * <ul>
 * <li>GET /api/internal/portfolio/summary</li>
 * </ul>
 */
@Path("/internal/portfolio")
public class PortfolioSummaryAPI extends AltoroAPI {

	@GET
	@Path("/summary")
	@Produces(MediaType.APPLICATION_JSON)
	public Response getPortfolioSummary(@Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		try {
			Account[] accounts = InternalApiSupport.resolveAccounts(user);
			double totalCashBalance = 0.0;
			JSONArray accountItems = new JSONArray();
			for (Account account : accounts) {
				totalCashBalance += account.getBalance();
				JSONObject item = new JSONObject();
				item.put("accountId", String.valueOf(account.getAccountId()));
				item.put("accountName", account.getAccountName());
				item.put("balance", Math.round(account.getBalance() * 100.0) / 100.0);
				accountItems.add(item);
			}

			JSONObject body = new JSONObject();
			body.put("username", user.getUsername());
			body.put("accountCount", accounts.length);
			body.put("totalCashBalance", Math.round(totalCashBalance * 100.0) / 100.0);
			body.put("accounts", accountItems);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to build portfolio summary");
		}
	}
}
