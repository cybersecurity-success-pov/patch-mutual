package com.ibm.security.appscan.altoromutual.api;

import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONArray;
import org.apache.wink.json4j.JSONObject;

import com.ibm.security.appscan.altoromutual.api.InternalApiSupport.FundInfo;

/**
 * Internal Service 1: Mutual Fund Catalog API.
 * <ul>
 * <li>GET /api/internal/funds?category=&lt;optional&gt;</li>
 * <li>GET /api/internal/funds/{ticker}</li>
 * </ul>
 */
@Path("/internal/funds")
public class FundCatalogAPI extends AltoroAPI {

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public Response listFunds(@QueryParam("category") String category) {
		try {
			String filter = category == null ? "" : category.trim().toLowerCase();
			JSONArray items = new JSONArray();
			for (FundInfo fund : InternalApiSupport.FUNDS.values()) {
				if (filter.length() == 0 || fund.category.toLowerCase().equals(filter)) {
					items.add(fund.toJson());
				}
			}
			JSONObject body = new JSONObject();
			body.put("count", items.length());
			body.put("funds", items);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to list funds");
		}
	}

	@GET
	@Path("/{ticker}")
	@Produces(MediaType.APPLICATION_JSON)
	public Response getFund(@PathParam("ticker") String ticker) {
		FundInfo fund = InternalApiSupport.findFund(ticker);
		if (fund == null) {
			return InternalApiSupport.error(Response.Status.NOT_FOUND, "Fund not found: " + ticker);
		}
		try {
			return InternalApiSupport.ok(fund.toJson());
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to load fund details");
		}
	}
}
