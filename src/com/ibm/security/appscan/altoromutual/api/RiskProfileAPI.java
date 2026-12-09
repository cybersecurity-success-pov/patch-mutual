package com.ibm.security.appscan.altoromutual.api;

import java.util.concurrent.ConcurrentHashMap;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.Consumes;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONException;
import org.apache.wink.json4j.JSONObject;

import com.ibm.security.appscan.altoromutual.model.User;

/**
 * Internal Service 7: Investor Risk Profile & Target Allocation API.
 * <ul>
 * <li>GET /api/internal/risk-profile</li>
 * <li>POST /api/internal/risk-profile</li>
 * </ul>
 */
@Path("/internal/risk-profile")
public class RiskProfileAPI extends AltoroAPI {

	private static final ConcurrentHashMap<String, String> PROFILES = new ConcurrentHashMap<String, String>();

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public Response getRiskProfile(@Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		try {
			String profile = PROFILES.get(user.getUsername());
			if (profile == null) {
				profile = "BALANCED";
			}
			return InternalApiSupport.ok(buildProfileJson(user.getUsername(), profile));
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to load risk profile");
		}
	}

	@POST
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public Response updateRiskProfile(String bodyJson, @Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		if (bodyJson == null || bodyJson.trim().length() == 0) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Request body is required");
		}
		try {
			JSONObject payload = new JSONObject(bodyJson);
			String tolerance = payload.optString("riskTolerance", "").trim().toUpperCase();
			if (!isValidTolerance(tolerance)) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST,
						"riskTolerance must be one of CONSERVATIVE, MODERATE, BALANCED, GROWTH, AGGRESSIVE");
			}
			PROFILES.put(user.getUsername(), tolerance);
			return InternalApiSupport.ok(buildProfileJson(user.getUsername(), tolerance));
		} catch (JSONException e) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Invalid JSON payload");
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to update risk profile");
		}
	}

	private static boolean isValidTolerance(String tolerance) {
		return "CONSERVATIVE".equals(tolerance) || "MODERATE".equals(tolerance) || "BALANCED".equals(tolerance)
				|| "GROWTH".equals(tolerance) || "AGGRESSIVE".equals(tolerance);
	}

	private static JSONObject buildProfileJson(String username, String tolerance) throws JSONException {
		int equity = 60;
		int fixedIncome = 30;
		int moneyMarket = 10;
		if ("CONSERVATIVE".equals(tolerance)) {
			equity = 20;
			fixedIncome = 55;
			moneyMarket = 25;
		} else if ("MODERATE".equals(tolerance)) {
			equity = 40;
			fixedIncome = 45;
			moneyMarket = 15;
		} else if ("GROWTH".equals(tolerance)) {
			equity = 80;
			fixedIncome = 15;
			moneyMarket = 5;
		} else if ("AGGRESSIVE".equals(tolerance)) {
			equity = 90;
			fixedIncome = 10;
			moneyMarket = 0;
		}
		JSONObject allocation = new JSONObject();
		allocation.put("equityPercent", equity);
		allocation.put("fixedIncomePercent", fixedIncome);
		allocation.put("moneyMarketPercent", moneyMarket);

		JSONObject body = new JSONObject();
		body.put("username", username);
		body.put("riskTolerance", tolerance);
		body.put("targetAllocation", allocation);
		return body;
	}
}
