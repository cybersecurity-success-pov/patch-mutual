package com.ibm.security.appscan.altoromutual.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONException;
import org.apache.wink.json4j.JSONObject;

import com.ibm.security.appscan.altoromutual.model.Account;
import com.ibm.security.appscan.altoromutual.model.User;
import com.ibm.security.appscan.altoromutual.util.OperationsUtil;

/**
 * Shared helpers and reference mutual-fund catalog for the internal API services.
 */
final class InternalApiSupport {

	static final class FundInfo {
		final String ticker;
		final String name;
		final String category;
		final double nav;
		final double dailyChange;
		final double expenseRatio;
		final double ytdReturn;
		final String riskRating;
		final double minimumInvestment;

		FundInfo(String ticker, String name, String category, double nav, double dailyChange,
				double expenseRatio, double ytdReturn, String riskRating, double minimumInvestment) {
			this.ticker = ticker;
			this.name = name;
			this.category = category;
			this.nav = nav;
			this.dailyChange = dailyChange;
			this.expenseRatio = expenseRatio;
			this.ytdReturn = ytdReturn;
			this.riskRating = riskRating;
			this.minimumInvestment = minimumInvestment;
		}

		JSONObject toJson() throws JSONException {
			JSONObject obj = new JSONObject();
			obj.put("ticker", ticker);
			obj.put("name", name);
			obj.put("category", category);
			obj.put("nav", nav);
			obj.put("dailyChange", dailyChange);
			obj.put("expenseRatio", expenseRatio);
			obj.put("ytdReturn", ytdReturn);
			obj.put("riskRating", riskRating);
			obj.put("minimumInvestment", minimumInvestment);
			return obj;
		}
	}

	static final Map<String, FundInfo> FUNDS;
	static {
		Map<String, FundInfo> map = new LinkedHashMap<String, FundInfo>();
		map.put("PMGX", new FundInfo("PMGX", "Patch Mutual Growth Fund", "Equity", 48.72, 0.41, 0.45, 12.8, "High", 1000.0));
		map.put("PMIX", new FundInfo("PMIX", "Patch Mutual S&P 500 Index Fund", "Index", 112.35, 0.62, 0.04, 10.4, "Moderate-High", 500.0));
		map.put("PMBF", new FundInfo("PMBF", "Patch Mutual Core Bond Fund", "Fixed Income", 19.84, -0.05, 0.25, 3.6, "Low-Moderate", 500.0));
		map.put("PMBL", new FundInfo("PMBL", "Patch Mutual Balanced Allocation Fund", "Balanced", 34.18, 0.19, 0.35, 7.9, "Moderate", 1000.0));
		map.put("PMMM", new FundInfo("PMMM", "Patch Mutual Prime Money Market", "Money Market", 1.00, 0.00, 0.12, 4.8, "Low", 100.0));
		FUNDS = Collections.unmodifiableMap(map);
	}

	private InternalApiSupport() {
	}

	static User resolveUser(HttpServletRequest request) {
		try {
			return OperationsUtil.getUser(request);
		} catch (Exception e) {
			return null;
		}
	}

	static Account[] resolveAccounts(User user) {
		if (user == null) {
			return new Account[0];
		}
		Account[] accounts = user.getAccounts();
		return accounts == null ? new Account[0] : accounts;
	}

	static boolean ownsAccount(User user, long accountId) {
		Account[] accounts = resolveAccounts(user);
		for (Account account : accounts) {
			if (account.getAccountId() == accountId) {
				return true;
			}
		}
		return false;
	}

	static FundInfo findFund(String ticker) {
		if (ticker == null) {
			return null;
		}
		return FUNDS.get(ticker.trim().toUpperCase());
	}

	static Response ok(JSONObject body) {
		return Response.status(Response.Status.OK)
				.entity(body.toString())
				.type(MediaType.APPLICATION_JSON_TYPE)
				.build();
	}

	static Response created(JSONObject body) {
		return Response.status(Response.Status.CREATED)
				.entity(body.toString())
				.type(MediaType.APPLICATION_JSON_TYPE)
				.build();
	}

	static Response error(Response.Status status, String message) {
		JSONObject body = new JSONObject();
		try {
			body.put("error", message);
		} catch (JSONException e) {
			// cannot happen for a String value
		}
		return Response.status(status)
				.entity(body.toString())
				.type(MediaType.APPLICATION_JSON_TYPE)
				.build();
	}
}
