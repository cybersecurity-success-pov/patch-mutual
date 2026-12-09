package com.ibm.security.appscan.altoromutual.api;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

import javax.ws.rs.core.Response;

import org.apache.wink.json4j.JSONObject;
import org.testng.annotations.Test;

import com.ibm.security.appscan.altoromutual.TestSupport;

public class InternalServicesAPITest {

	private static final String JSMITH = TestSupport.bearer("jsmith", "demo1234");
	private static final String JDOE = TestSupport.bearer("jdoe", "demo1234");

	@Test
	public void fundCatalogListsAndFiltersFunds() throws Exception {
		FundCatalogAPI api = new FundCatalogAPI();

		Response all = api.listFunds(null);
		assertEquals(all.getStatus(), 200);
		assertEquals(new JSONObject((String) all.getEntity()).getInt("count"), 5);

		Response filtered = api.listFunds("equity");
		assertEquals(filtered.getStatus(), 200);
		assertEquals(new JSONObject((String) filtered.getEntity()).getInt("count"), 1);

		Response single = api.getFund("pmgx");
		assertEquals(single.getStatus(), 200);
		assertEquals(new JSONObject((String) single.getEntity()).getString("ticker"), "PMGX");

		assertEquals(api.getFund("UNKNOWN").getStatus(), 404);
	}

	@Test
	public void navPricingReturnsLatestAndHistory() throws Exception {
		NavPricingAPI api = new NavPricingAPI();

		Response latest = api.getLatestNav("PMIX");
		assertEquals(latest.getStatus(), 200);
		assertEquals(new JSONObject((String) latest.getEntity()).getString("ticker"), "PMIX");

		Response history = api.getNavHistory("PMIX", 5);
		assertEquals(history.getStatus(), 200);
		JSONObject body = new JSONObject((String) history.getEntity());
		assertEquals(body.getInt("days"), 5);
		assertEquals(body.getJSONArray("history").length(), 5);

		assertEquals(api.getNavHistory("PMIX", 0).getStatus(), 400);
		assertEquals(api.getLatestNav("NOPE").getStatus(), 404);
	}

	@Test
	public void portfolioSummaryReturnsCallerAccounts() throws Exception {
		PortfolioSummaryAPI api = new PortfolioSummaryAPI();
		Response response = api.getPortfolioSummary(TestSupport.request(JSMITH, null));
		assertEquals(response.getStatus(), 200);
		JSONObject body = new JSONObject((String) response.getEntity());
		assertEquals(body.getString("username"), "jsmith");
		assertTrue(body.getInt("accountCount") >= 1);
	}

	@Test
	public void fundOrdersValidateOwnershipAndPersist() throws Exception {
		FundOrderAPI api = new FundOrderAPI();

		Response forbidden = api.placeOrder(
				"{\"accountId\":\"800002\",\"ticker\":\"PMGX\",\"side\":\"BUY\",\"amount\":500}",
				TestSupport.request(JDOE, null));
		assertEquals(forbidden.getStatus(), 403);

		Response created = api.placeOrder(
				"{\"accountId\":\"800002\",\"ticker\":\"PMGX\",\"side\":\"BUY\",\"amount\":1000}",
				TestSupport.request(JSMITH, null));
		assertEquals(created.getStatus(), 201);
		assertEquals(new JSONObject((String) created.getEntity()).getString("status"), "SUBMITTED");

		Response list = api.listOrders(TestSupport.request(JSMITH, null));
		assertEquals(list.getStatus(), 200);
		assertTrue(new JSONObject((String) list.getEntity()).getInt("count") >= 1);
	}

	@Test
	public void dividendScheduleListsAndFiltersByTicker() throws Exception {
		DividendScheduleAPI api = new DividendScheduleAPI();

		Response all = api.getDividendSchedule(null);
		assertEquals(all.getStatus(), 200);
		assertEquals(new JSONObject((String) all.getEntity()).getInt("count"), 5);

		Response filtered = api.getDividendSchedule("PMBF");
		assertEquals(filtered.getStatus(), 200);
		assertEquals(new JSONObject((String) filtered.getEntity()).getInt("count"), 1);
	}

	@Test
	public void watchlistSupportsAddListAndRemove() throws Exception {
		WatchlistAPI api = new WatchlistAPI();

		Response added = api.addToWatchlist("{\"ticker\":\"PMBL\"}", TestSupport.request(JSMITH, null));
		assertEquals(added.getStatus(), 201);

		Response list = api.getWatchlist(TestSupport.request(JSMITH, null));
		assertEquals(list.getStatus(), 200);
		assertTrue(new JSONObject((String) list.getEntity()).getInt("count") >= 1);

		Response removed = api.removeFromWatchlist("PMBL", TestSupport.request(JSMITH, null));
		assertEquals(removed.getStatus(), 200);
		assertEquals(api.removeFromWatchlist("PMBL", TestSupport.request(JSMITH, null)).getStatus(), 404);
	}

	@Test
	public void riskProfileGetsDefaultAndUpdatesAllocation() throws Exception {
		RiskProfileAPI api = new RiskProfileAPI();

		Response initial = api.getRiskProfile(TestSupport.request(JSMITH, null));
		assertEquals(initial.getStatus(), 200);
		assertEquals(new JSONObject((String) initial.getEntity()).getString("riskTolerance"), "BALANCED");

		Response updated = api.updateRiskProfile("{\"riskTolerance\":\"GROWTH\"}", TestSupport.request(JSMITH, null));
		assertEquals(updated.getStatus(), 200);
		JSONObject body = new JSONObject((String) updated.getEntity());
		assertEquals(body.getString("riskTolerance"), "GROWTH");
		assertEquals(body.getJSONObject("targetAllocation").getInt("equityPercent"), 80);

		assertEquals(api.updateRiskProfile("{\"riskTolerance\":\"INVALID\"}", TestSupport.request(JSMITH, null)).getStatus(), 400);
	}

	@Test
	public void autoInvestCreatesAndListsPlans() throws Exception {
		AutoInvestAPI api = new AutoInvestAPI();

		Response forbidden = api.createPlan(
				"{\"accountId\":\"800002\",\"ticker\":\"PMIX\",\"amount\":250,\"frequency\":\"MONTHLY\"}",
				TestSupport.request(JDOE, null));
		assertEquals(forbidden.getStatus(), 403);

		Response created = api.createPlan(
				"{\"accountId\":\"800002\",\"ticker\":\"PMIX\",\"amount\":250,\"frequency\":\"MONTHLY\"}",
				TestSupport.request(JSMITH, null));
		assertEquals(created.getStatus(), 201);

		Response list = api.listPlans(TestSupport.request(JSMITH, null));
		assertEquals(list.getStatus(), 200);
		assertTrue(new JSONObject((String) list.getEntity()).getInt("count") >= 1);
	}

	@Test
	public void taxDocumentsListsAndFiltersByYear() throws Exception {
		TaxDocumentAPI api = new TaxDocumentAPI();

		Response all = api.listTaxDocuments(null, TestSupport.request(JSMITH, null));
		assertEquals(all.getStatus(), 200);
		int allCount = new JSONObject((String) all.getEntity()).getInt("count");
		assertTrue(allCount >= 4);

		Response year2025 = api.listTaxDocuments(Integer.valueOf(2025), TestSupport.request(JSMITH, null));
		assertEquals(year2025.getStatus(), 200);
		assertEquals(new JSONObject((String) year2025.getEntity()).getInt("count"), allCount / 2);
	}

	@Test
	public void advisorNotesCreatesAndListsNotes() throws Exception {
		AdvisorNoteAPI api = new AdvisorNoteAPI();

		assertEquals(api.addNote("{\"subject\":\"\",\"note\":\"\"}", TestSupport.request(JSMITH, null)).getStatus(), 400);

		Response created = api.addNote(
				"{\"subject\":\"Rebalance Q4\",\"note\":\"Shift 10% into PMBF before year-end\"}",
				TestSupport.request(JSMITH, null));
		assertEquals(created.getStatus(), 201);

		Response list = api.listNotes(TestSupport.request(JSMITH, null));
		assertEquals(list.getStatus(), 200);
		assertTrue(new JSONObject((String) list.getEntity()).getInt("count") >= 1);
	}
}
