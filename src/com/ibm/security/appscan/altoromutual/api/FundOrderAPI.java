package com.ibm.security.appscan.altoromutual.api;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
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
 * Internal Service 4: Mutual Fund Order Execution API.
 * <ul>
 * <li>GET /api/internal/orders</li>
 * <li>POST /api/internal/orders</li>
 * </ul>
 */
@Path("/internal/orders")
public class FundOrderAPI extends AltoroAPI {

	private static final AtomicLong ORDER_SEQ = new AtomicLong(1000L);
	private static final ConcurrentHashMap<String, List<JSONObject>> ORDERS_BY_USER = new ConcurrentHashMap<String, List<JSONObject>>();

	@GET
	@Produces(MediaType.APPLICATION_JSON)
	public Response listOrders(@Context HttpServletRequest request) {
		User user = InternalApiSupport.resolveUser(request);
		if (user == null) {
			return InternalApiSupport.error(Response.Status.UNAUTHORIZED, "Unable to resolve the authenticated user");
		}
		try {
			List<JSONObject> orders = ORDERS_BY_USER.get(user.getUsername());
			JSONArray items = new JSONArray();
			if (orders != null) {
				synchronized (orders) {
					for (JSONObject order : orders) {
						items.add(order);
					}
				}
			}
			JSONObject body = new JSONObject();
			body.put("count", items.length());
			body.put("orders", items);
			return InternalApiSupport.ok(body);
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to list orders");
		}
	}

	@POST
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public Response placeOrder(String bodyJson, @Context HttpServletRequest request) {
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
			String side = payload.optString("side", "").trim().toUpperCase();
			double amount = payload.optDouble("amount", -1.0);
			long accountId = Long.parseLong(payload.optString("accountId", "-1").trim());

			FundInfo fund = InternalApiSupport.findFund(ticker);
			if (fund == null) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Unknown fund ticker: " + ticker);
			}
			if (!"BUY".equals(side) && !"SELL".equals(side)) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Order side must be BUY or SELL");
			}
			if (amount <= 0.0) {
				return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Order amount must be positive");
			}
			if (!InternalApiSupport.ownsAccount(user, accountId)) {
				return InternalApiSupport.error(Response.Status.FORBIDDEN, "Account does not belong to caller");
			}

			double estimatedShares = Math.round((amount / fund.nav) * 10000.0) / 10000.0;
			JSONObject order = new JSONObject();
			order.put("orderId", "ORD-" + ORDER_SEQ.incrementAndGet());
			order.put("accountId", String.valueOf(accountId));
			order.put("ticker", fund.ticker);
			order.put("side", side);
			order.put("amount", amount);
			order.put("nav", fund.nav);
			order.put("estimatedShares", estimatedShares);
			order.put("status", "SUBMITTED");
			order.put("submittedAt", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'").format(new Date()));

			List<JSONObject> userOrders = ORDERS_BY_USER.get(user.getUsername());
			if (userOrders == null) {
				List<JSONObject> created = new ArrayList<JSONObject>();
				List<JSONObject> existing = ORDERS_BY_USER.putIfAbsent(user.getUsername(), created);
				userOrders = existing != null ? existing : created;
			}
			synchronized (userOrders) {
				userOrders.add(order);
			}

			return InternalApiSupport.created(order);
		} catch (NumberFormatException e) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Invalid accountId");
		} catch (JSONException e) {
			return InternalApiSupport.error(Response.Status.BAD_REQUEST, "Invalid JSON payload");
		} catch (Exception e) {
			return InternalApiSupport.error(Response.Status.INTERNAL_SERVER_ERROR, "Unable to place order");
		}
	}
}
