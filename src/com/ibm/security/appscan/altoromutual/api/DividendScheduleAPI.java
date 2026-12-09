package com.ibm.security.appscan.altoromutual.api;

import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONArray;
import org.apache.wink.json4j.JSONException;
import org.apache.wink.json4j.JSONObject;

/**
 * Internal Service 5: Dividend & Distribution Schedule API.
 * <ul>
 * <li>GET /api/internal/dividends?ticker=&lt;optional&gt;</li>
 * </ul>
 */
@Path("/internal/dividends")
public class DividendScheduleAPI extends AltoroAPI {

	private static final String[][] DISTRIBUTIONS = new String[][] {
			{ "PMGX", "2026-12-18", "2026-12-22", "0.42", "Capital Gain" },
			{ "PMIX", "2026-12-15", "2026-12-19", "0.68", "Quarterly Dividend" },
			{ "PMBF", "2026-12-28", "2026-12-31", "0.09", "Monthly Income" },
			{ "PMBL", "2026-12-20", "2026-12-24", "0.27", "Quarterly Dividend" },
			{ "PMMM", "2026-12-30", "2026-12-31", "0.004", "Monthly Yield" }
	};

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public Response getDividendSchedule(@QueryParam("ticker") String ticker) {
		try {
			String filter = ticker == null ? "" : ticker.trim().toUpperCase();
			JSONArray items = new JSONArray();
			for (String[] row : DISTRIBUTIONS) {
				if (filter.length() == 0 || row[0].equals(filter)) {
					items.add(toJson(row));
				}
			}
			JSONObject body = new JSONObject();
			body.put("count", items.length());
			body.put("distributions", items);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to retrieve dividend schedule");
		}
	}

	private static JSONObject toJson(String[] row) throws JSONException {
		JSONObject obj = new JSONObject();
		obj.put("ticker", row[0]);
		obj.put("exDate", row[1]);
		obj.put("payDate", row[2]);
		obj.put("amountPerShare", Double.parseDouble(row[3]));
		obj.put("type", row[4]);
		return obj;
	}
}
