package com.ibm.security.appscan.altoromutual.api;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.Consumes;
import javax.ws.rs.DELETE;
import javax.ws.rs.GET;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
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
 * Internal Service 6: Fund Watchlist API.
 * <ul>
 * <li>GET /api/internal/watchlist</li>
 * <li>POST /api/internal/watchlist</li>
 * <li>DELETE /api/internal/watchlist/{ticker}</li>
 * </ul>
 */
@Path("/internal/watchlist")
public class WatchlistAPI extends AltoroAPI {

	private static final ConcurrentHashMap<String, Set<String>> WATCHLISTS = new ConcurrentHashMap<String, Set<String>>();

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public Response getWatchlist(@Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		try {
			Set<String> tickers = getOrCreateSet(user.getUsername());
			JSONArray items = new JSONArray();
			synchronized (tickers) {
				for (String ticker : tickers) {
					FundInfo fund = InternalApiSupport.findFund(ticker);
					if (fund != null) {
						items.add(fund.toJson());
					}
				}
			}
			JSONObject body = new JSONObject();
			body.put("count", items.length());
			body.put("watchlist", items);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to load watchlist");
		}
	}

	@POST
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public Response addToWatchlist(String bodyJson, @Context HttpServletRequest request) {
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
			FundInfo fund = InternalApiSupport.findFund(ticker);
			if (fund == null) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Unknown fund ticker: " + ticker);
			}
			Set<String> tickers = getOrCreateSet(user.getUsername());
			synchronized (tickers) {
				tickers.add(fund.ticker);
			}
			JSONObject body = new JSONObject();
			body.put("ticker", fund.ticker);
			body.put("status", "ADDED");
			return InternalApiSupport.created(body);
		} catch (JSONException e) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Invalid JSON payload");
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to update watchlist");
		}
	}

	@DELETE
	@Path("/{ticker}")
	@Produces(MediaType.APPLICATION_JSON)
	public Response removeFromWatchlist(@PathParam("ticker") String ticker, @Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		try {
			String normalized = ticker == null ? "" : ticker.trim().toUpperCase();
			Set<String> tickers = getOrCreateSet(user.getUsername());
			boolean removed;
			synchronized (tickers) {
				removed = tickers.remove(normalized);
			}
			if (!removed) {
				return InternalApiSupport.error(Response.Status.NOT_FOUND, "Ticker not in watchlist: " + normalized);
			}
			JSONObject body = new JSONObject();
			body.put("ticker", normalized);
			body.put("status", "REMOVED");
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to update watchlist");
		}
	}

	private static Set<String> getOrCreateSet(String username) {
		Set<String> set = WATCHLISTS.get(username);
		if (set == null) {
			Set<String> created = Collections.synchronizedSet(new LinkedHashSet<String>());
			Set<String> existing = WATCHLISTS.putIfAbsent(username, created);
			set = existing != null ? existing : created;
		}
		return set;
	}
}
