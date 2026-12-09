package com.ibm.security.appscan.altoromutual.api;

import java.text.SimpleDateFormat;
import java.util.Calendar;

import javax.ws.rs.DefaultValue;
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
 * Internal Service 2: Net Asset Value (NAV) Pricing API.
 * <ul>
 * <li>GET /api/internal/nav/{ticker}</li>
 * <li>GET /api/internal/nav/{ticker}/history?days=7</li>
 * </ul>
 */
@Path("/internal/nav")
public class NavPricingAPI extends AltoroAPI {

	private static final int MAX_HISTORY_DAYS = 30;

	@GET
	@Path("/{ticker}")
	@Produces(MediaType.APPLICATION_JSON)
	public Response getLatestNav(@PathParam("ticker") String ticker) {
		FundInfo fund = InternalApiSupport.findFund(ticker);
		if (fund == null) {
			return InternalApiSupport.error(Response.Status.NOT_FOUND, "Fund not found: " + ticker);
		}
		try {
			double previousNav = Math.round((fund.nav - fund.dailyChange) * 100.0) / 100.0;
			double pctChange = previousNav == 0.0 ? 0.0 : Math.round((fund.dailyChange / previousNav) * 10000.0) / 100.0;

			JSONObject body = new JSONObject();
			body.put("ticker", fund.ticker);
			body.put("name", fund.name);
			body.put("nav", fund.nav);
			body.put("previousNav", previousNav);
			body.put("dailyChange", fund.dailyChange);
			body.put("percentChange", pctChange);
			body.put("asOfDate", new SimpleDateFormat("yyyy-MM-dd").format(Calendar.getInstance().getTime()));
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to retrieve NAV");
		}
	}

	@GET
	@Path("/{ticker}/history")
	@Produces(MediaType.APPLICATION_JSON)
	public Response getNavHistory(@PathParam("ticker") String ticker,
			@DefaultValue("7") @QueryParam("days") int days) {
		FundInfo fund = InternalApiSupport.findFund(ticker);
		if (fund == null) {
			return InternalApiSupport.error(Response.Status.NOT_FOUND, "Fund not found: " + ticker);
		}
		if (days < 1 || days > MAX_HISTORY_DAYS) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST,
					"Parameter 'days' must be between 1 and " + MAX_HISTORY_DAYS);
		}
		try {
			SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
			JSONArray history = new JSONArray();
			Calendar cal = Calendar.getInstance();
			for (int i = 0; i < days; i++) {
				double offset = (i % 3 == 0 ? -0.15 : 0.12) * i;
				double simulatedNav = Math.max(1.0, Math.round((fund.nav - offset) * 100.0) / 100.0);
				JSONObject point = new JSONObject();
				point.put("date", sdf.format(cal.getTime()));
				point.put("nav", simulatedNav);
				history.add(point);
				cal.add(Calendar.DAY_OF_MONTH, -1);
			}
			JSONObject body = new JSONObject();
			body.put("ticker", fund.ticker);
			body.put("days", days);
			body.put("history", history);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to retrieve NAV history");
		}
	}
}
