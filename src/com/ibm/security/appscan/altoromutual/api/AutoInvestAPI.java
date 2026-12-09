package com.ibm.security.appscan.altoromutual.api;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.Consumes;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONArray;
import org.apache.wink.json4j.JSONException;
import org.apache.wink.json4j.JSONObject;

import com.ibm.security.appscan.altoromutual.api.InternalApiSupport.FundInfo;
import com.ibm.security.appscan.altoromutual.model.User;

/**
 * Internal Service 8: Recurring Auto-Invest (SIP) Plan API.
 * <ul>
 * <li>GET /api/internal/auto-invest</li>
 * <li>POST /api/internal/auto-invest</li>
 * </ul>
 */
@Path("/internal/auto-invest")
public class AutoInvestAPI extends AltoroAPI {

	private static final AtomicLong PLAN_SEQ = new AtomicLong(500L);
	private static final ConcurrentHashMap<String, List<JSONObject>> PLANS_BY_USER = new ConcurrentHashMap<String, List<JSONObject>>();

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public Response listPlans(@Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		try {
			List<JSONObject> plans = PLANS_BY_USER.get(user.getUsername());
			JSONArray items = new JSONArray();
			if (plans != null) {
				synchronized (plans) {
					for (JSONObject plan : plans) {
						items.add(plan);
					}
				}
			}
			JSONObject body = new JSONObject();
			body.put("count", items.length());
			body.put("plans", items);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to list auto-invest plans");
		}
	}

	@POST
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public Response createPlan(String bodyJson, @Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		if (bodyJson == null || bodyJson.trim().length() == 0) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Request body is required");
		}
		try {
			JSONObject payload = new JSONObject(bodyJson);
			String ticker = payload.optString("ticker", "").trim().toUpperCase();
			String frequency = payload.optString("frequency", "").trim().toUpperCase();
			double amount = payload.optDouble("amount", -1.0);
			long accountId = Long.parseLong(payload.optString("accountId", "-1").trim());

			FundInfo fund = InternalApiSupport.findFund(ticker);
			if (fund == null) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Unknown fund ticker: " + ticker);
			}
			if (!"WEEKLY".equals(frequency) && !"BIWEEKLY".equals(frequency) && !"MONTHLY".equals(frequency)) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST, "frequency must be WEEKLY, BIWEEKLY, or MONTHLY");
			}
			if (amount <= 0.0) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST, "amount must be positive");
			}
			if (!InternalApiSupport.ownsAccount(user, accountId)) {
				return InternalApiSupport.error(Response.Status.FORBIDDEN, "Account does not belong to caller");
			}

			JSONObject plan = new JSONObject();
			plan.put("planId", "SIP-" + PLAN_SEQ.incrementAndGet());
			plan.put("accountId", String.valueOf(accountId));
			plan.put("ticker", fund.ticker);
			plan.put("amount", amount);
			plan.put("frequency", frequency);
			plan.put("status", "ACTIVE");

			List<JSONObject> userPlans = PLANS_BY_USER.get(user.getUsername());
			if (userPlans == null) {
				List<JSONObject> created = new ArrayList<JSONObject>();
				List<JSONObject> existing = PLANS_BY_USER.putIfAbsent(user.getUsername(), created);
				userPlans = existing != null ? existing : created;
			}
			synchronized (userPlans) {
				userPlans.add(plan);
			}
			return InternalApiSupport.created(plan);
		} catch (NumberFormatException e) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Invalid accountId");
		} catch (JSONException e) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Invalid JSON payload");
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to create auto-invest plan");
		}
	}
}
