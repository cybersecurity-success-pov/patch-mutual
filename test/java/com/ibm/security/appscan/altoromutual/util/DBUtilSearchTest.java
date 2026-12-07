package com.ibm.security.appscan.altoromutual.util;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;

import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import com.ibm.security.appscan.altoromutual.TestSupport;
import com.ibm.security.appscan.altoromutual.model.Account;
import com.ibm.security.appscan.altoromutual.model.Transaction;

/**
 * Runs against the embedded Derby DB seeded by DBUtil.initDB.
 * jsmith owns 800002 (Savings) and 800003 (Checking); jdoe owns 800004 and 800005.
 */
public class DBUtilSearchTest {

	private Account[] jsmith;
	private Account[] jdoe;

	@BeforeClass
	public void loadAccounts() throws Exception {
		TestSupport.setProperties((String[]) null);
		jsmith = new Account[] { DBUtil.getAccount(800002L), DBUtil.getAccount(800003L) };
		jdoe = new Account[] { DBUtil.getAccount(800004L), DBUtil.getAccount(800005L) };
	}

	@Test
	public void findsDescriptionsCaseInsensitively() throws Exception {
		assertEquals(DBUtil.searchTransactions("rent", jsmith, 0).length, 2);
		assertEquals(DBUtil.searchTransactions("RENT", jsmith, 0).length, 2);
		assertEquals(DBUtil.searchTransactions("Riverside", jsmith, 0).length, 1);
	}

	@Test
	public void populatesDescriptionAndNotes() throws Exception {
		Transaction[] rows = DBUtil.searchTransactions("riverside", jsmith, 0);
		assertEquals(rows.length, 1);
		Transaction t = rows[0];
		assertEquals(t.getAccountId(), 800003L);
		assertEquals(t.getAmount(), -1100.00, 0.001);
		assertEquals(t.getDescription(), "Rent payment - Riverside Apartments");
		assertNotNull(t.getNotes());
		assertTrue(t.getNotes().startsWith("## Rent"));
		assertNotNull(t.getDate());
	}

	@Test
	public void restrictsResultsToGivenAccounts() throws Exception {
		assertEquals(DBUtil.searchTransactions("beanbox", jsmith, 0).length, 0);
		Transaction[] rows = DBUtil.searchTransactions("beanbox", jdoe, 0);
		assertEquals(rows.length, 6);
		for (Transaction t : rows)
			assertTrue(t.getAccountId() == 800004L || t.getAccountId() == 800005L);
	}

	@Test
	public void treatsLikeWildcardsLiterally() throws Exception {
		assertEquals(DBUtil.searchTransactions("%", jsmith, 0).length, 0);
		assertEquals(DBUtil.searchTransactions("_", jsmith, 0).length, 0);
		assertEquals(DBUtil.searchTransactions("!", jsmith, 0).length, 0);
	}

	@Test
	public void treatsSqlMetacharactersLiterally() throws Exception {
		assertEquals(DBUtil.searchTransactions("' OR '1'='1", jsmith, 0).length, 0);
		assertEquals(DBUtil.searchTransactions("x') OR 1=1 --", jsmith, 0).length, 0);
	}

	@Test
	public void honoursMaxRows() throws Exception {
		assertEquals(DBUtil.searchTransactions("transfer", jsmith, 1).length, 1);
		assertTrue(DBUtil.searchTransactions("transfer", jsmith, 0).length > 1);
	}

	@Test
	public void returnsNewestFirst() throws Exception {
		Transaction[] rows = DBUtil.searchTransactions("transfer", jsmith, 0);
		for (int i = 1; i < rows.length; i++)
			assertFalse(rows[i].getDate().after(rows[i - 1].getDate()));
	}

	@Test
	public void emptyInputsReturnEmptyArray() throws Exception {
		assertEquals(DBUtil.searchTransactions(null, jsmith, 0).length, 0);
		assertEquals(DBUtil.searchTransactions("rent", null, 0).length, 0);
		assertEquals(DBUtil.searchTransactions("rent", new Account[0], 0).length, 0);
	}
}
