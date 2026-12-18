package vn.invest.test;

import java.math.BigDecimal;
import java.sql.Timestamp;

import org.compiere.model.*;
import org.compiere.process.DocAction;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.TimeUtil;
import org.compiere.util.Trx;
import org.eclipse.equinox.app.IApplicationContext;

import vn.invest.install.InstallApplication;
import vn.invest.model.*;

/** Dữ liệu mẫu: mã, giá và công ty đều không có thật. */
public class DemoData extends InstallApplication {

	protected int client, org;
	protected MInvPortfolio trading, htm;
	protected MInvSecurity stock, bondT, bondH;
	protected int bank, companyBank, transferCharge;

	@Override
	public Object start(IApplicationContext c) throws Exception {
		try {
			connect();
			login();
			run();
			say("HOAN TAT");
		} catch (Throwable t) {
			t.printStackTrace();
			say("LOI " + t);
		}
		return EXIT_OK;
	}

	protected void login() { tenantLogin(System.getProperty("inv.tenant")); }

	protected void run() throws Exception {
		if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM INV_Trade WHERE AD_Client_ID=?", client) > 0) {
			say("Đã có giao dịch, bỏ qua");
			return;
		}
		master("MAU");
		deposit(d(10, 1), "10000000000");
		ok(trade(trading, stock, "B", d(10, 5), d(10, 7), "100000", "25000", "3750000", "0", "0"));
		ok(trade(trading, stock, "B", d(10, 20), d(10, 22), "50000", "28000", "2100000", "0", "0"));
		ok(event(trading, stock, "D", d(10, 26), d(11, 10), "AmtPerUnit", "1000"));
		ok(trade(trading, stock, "S", d(11, 9), d(11, 11), "60000", "30000", "2700000", "1800000", "0"));
		MInvEvent bonus = event(trading, stock, "K", d(11, 16), d(11, 16), "RatioHeld", "10");
		bonus.set("RatioNew", n("1"));
		ok(bonus);
		ok(trade(htm, bondH, "B", d(10, 15), d(10, 15), "10000", "98000", "1000000", "0", "0"));
		price(stock, d(11, 30), "21000");
		ok(periodEnd(trading, "V", d(11, 30)));
		ok(periodEnd(htm, "A", d(11, 30)));
		MInvTrade draft = trade(trading, stock, "S", d(12, 15), d(12, 17), "20000", "24000", "720000", "480000", "0");
		draft.set("Description", "Nháp để bấm thử Hoàn tất");
		draft.saveEx();
	}

	protected void tenantLogin(String tenant) {
		client = DB.getSQLValueEx(null, "SELECT AD_Client_ID FROM AD_Client WHERE Name=?", tenant);
		org = DB.getSQLValueEx(null, "SELECT MIN(AD_Org_ID) FROM AD_Org WHERE AD_Client_ID=?", client);
		int role = DB.getSQLValueEx(null, "SELECT MIN(AD_Role_ID) FROM AD_Role WHERE AD_Client_ID=? AND Name LIKE '%Admin'", client);
		int user = DB.getSQLValueEx(null, "SELECT MIN(AD_User_ID) FROM AD_User_Roles WHERE AD_Client_ID=? AND AD_Role_ID=?", client, role);
		Env.setContext(ctx, Env.AD_CLIENT_ID, client);
		Env.setContext(ctx, Env.AD_ORG_ID, org);
		Env.setContext(ctx, Env.AD_USER_ID, user);
		Env.setContext(ctx, Env.AD_ROLE_ID, role);
		Env.setContext(ctx, Env.LANGUAGE, "en_US");
		Env.setContext(ctx, Env.DATE, d(12, 15));
		MRole.getDefault(ctx, true);
		Env.setContext(ctx, Env.C_ACCTSCHEMA_ID, MAcctSchema.getClientAcctSchema(ctx, client)[0].get_ID());
		Env.setContext(ctx, Env.C_CURRENCY_ID, MClient.get(ctx, client).getC_Currency_ID());
	}

	protected static Timestamp d(int m, int day) { return TimeUtil.getDay(2026, m, day); }
	protected static BigDecimal n(String s) { return new BigDecimal(s); }

	protected int ev(String value) {
		int id = DB.getSQLValueEx(null, "SELECT C_ElementValue_ID FROM C_ElementValue WHERE AD_Client_ID=? AND Value=?", client, value);
		if (id <= 0) throw new IllegalStateException("Thiếu tài khoản " + value);
		return id;
	}

	protected void master(String suffix) {
		int bp = DB.getSQLValueEx(null, "SELECT C_BPartner_ID FROM C_BPartner WHERE AD_Client_ID=? AND Value='CTCK'", client);
		if (bp <= 0) {
			MBPartner b = new MBPartner(ctx, 0, null);
			b.setAD_Org_ID(0);
			b.setValue("CTCK");
			b.setName("Công ty chứng khoán Mẫu");
			b.setIsVendor(true);
			b.setIsCustomer(true);
			b.saveEx();
			MLocation loc = new MLocation(ctx, 340, 0, "TP.HCM", null);
			loc.saveEx();
			MBPartnerLocation bl = new MBPartnerLocation(b);
			bl.setC_Location_ID(loc.get_ID());
			bl.saveEx();
			bp = b.get_ID();
		}
		int charge = DB.getSQLValueEx(null, "SELECT C_Charge_ID FROM C_Charge WHERE AD_Client_ID=? AND Name='Bù trừ thanh toán chứng khoán'", client);
		if (charge <= 0) {
			MCharge ch = new MCharge(ctx, 0, null);
			ch.setAD_Org_ID(0);
			ch.setName("Bù trừ thanh toán chứng khoán");
			ch.setC_TaxCategory_ID(DB.getSQLValueEx(null, "SELECT MIN(C_TaxCategory_ID) FROM C_TaxCategory WHERE AD_Client_ID=?", client));
			ch.setChargeAmt(BigDecimal.ZERO);
			ch.saveEx();
			charge = ch.get_ID();
			int as = Env.getContextAsInt(ctx, Env.C_ACCTSCHEMA_ID);
			MAccount a = MAccount.get(ctx, client, 0, as, ev("1388"), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, null);
			DB.executeUpdateEx("UPDATE C_Charge_Acct SET Ch_Expense_Acct=? WHERE C_Charge_ID=? AND C_AcctSchema_ID=?", new Object[] { a.get_ID(), charge, as }, null);
		}
		int cur = Env.getContextAsInt(ctx, Env.C_CURRENCY_ID);
		bank = DB.getSQLValueEx(null, "SELECT MIN(C_BankAccount_ID) FROM C_BankAccount WHERE AD_Client_ID=? AND C_Currency_ID=? AND Value='MAU-CK'", client, cur);
		companyBank = DB.getSQLValueEx(null, "SELECT MIN(C_BankAccount_ID) FROM C_BankAccount WHERE AD_Client_ID=? AND C_Currency_ID=? AND C_BankAccount_ID<>?", client, cur, bank);
		transferCharge = DB.getSQLValueEx(null, "SELECT C_Charge_ID FROM C_Charge WHERE AD_Client_ID=? AND Name='Chuyển tiền nội bộ (mẫu)'", client);
		if (transferCharge <= 0) {
			MCharge ch = new MCharge(ctx, 0, null);
			ch.setAD_Org_ID(0);
			ch.setName("Chuyển tiền nội bộ (mẫu)");
			ch.setC_TaxCategory_ID(DB.getSQLValueEx(null, "SELECT MIN(C_TaxCategory_ID) FROM C_TaxCategory WHERE AD_Client_ID=?", client));
			ch.setChargeAmt(BigDecimal.ZERO);
			ch.saveEx();
			transferCharge = ch.get_ID();
		}
		trading = portfolio("KD-" + suffix, "Cổ phiếu kinh doanh (mẫu)", "T", "1211", bp, charge, bank);
		htm = portfolio("DH-" + suffix, "Trái phiếu nắm giữ đến đáo hạn (mẫu)", "H", "1282", bp, charge, bank);
		stock = security("CP-" + suffix, "Cổ phiếu mẫu", false, null, null);
		bondT = null;
		bondH = security("TP-" + suffix, "Trái phiếu mẫu 10%/năm", true, "100000", d(12, 31));
	}

	/** Chuyển tiền từ tài khoản ngân hàng của công ty sang tài khoản tại công ty chứng khoán: một phiếu chi, một phiếu thu */
	protected void deposit(Timestamp date, String amount) {
		for (boolean in : new boolean[] { false, true }) {
			MPayment p = new MPayment(ctx, 0, null);
			p.setAD_Org_ID(org);
			p.setC_DocType_ID(in);
			p.setC_BankAccount_ID(in ? bank : companyBank);
			p.setC_BPartner_ID(DB.getSQLValueEx(null, "SELECT C_BPartner_ID FROM C_BPartner WHERE AD_Client_ID=? AND Value='CTCK'", client));
			p.setC_Charge_ID(transferCharge);
			p.setTenderType(MPayment.TENDERTYPE_DirectDeposit);
			p.setAmount(Env.getContextAsInt(ctx, Env.C_CURRENCY_ID), n(amount));
			p.setDateTrx(date);
			p.setDateAcct(date);
			p.setDescription("Chuyển tiền sang tài khoản chứng khoán");
			p.saveEx();
			p.setDocAction(DocAction.ACTION_Complete);
			if (!p.processIt(DocAction.ACTION_Complete)) throw new IllegalStateException("chuyển tiền: " + p.getProcessMsg());
			p.saveEx();
		}
	}

	protected MInvProposal proposal(MInvPortfolio p, MInvSecurity s, String type, Timestamp date, Timestamp valid, String qty, String limit) {
		MInvProposal x = new MInvProposal(ctx, 0, null);
		x.set("INV_Portfolio_ID", p.get_ID());
		x.set("INV_Security_ID", s.get_ID());
		x.set("TradeType", type);
		x.set("DateAcct", date);
		x.set("DateValid", valid);
		x.set("QtyMax", n(qty));
		x.set("PriceLimit", n(limit));
		x.saveEx();
		return x;
	}

	protected MInvPortfolio portfolio(String value, String name, String cls, String asset, int bp, int charge, int bank) {
		MInvPortfolio p = new MInvPortfolio(ctx, 0, null);
		p.setAD_Org_ID(org);
		p.set("Value", value);
		p.set("Name", name);
		p.set("PortfolioClass", cls);
		p.set("MaxAmt", n("5000000000"));
		p.set("C_BPartner_ID", bp);
		p.set("C_Charge_ID", charge);
		p.set("C_BankAccount_ID", bank);
		String[][] a = { { "AssetAcct_ID", asset }, { "FeeAcct_ID", "6356" }, { "GainAcct_ID", "5154" }, { "LossAcct_ID", "6354" }, { "DividendAcct_ID", "5155" },
				{ "InterestAcct_ID", "5156" }, { "InterestRecvAcct_ID", "1388" }, { "ProvisionAcct_ID", "2291" }, { "ProvExpenseAcct_ID", "6355" } };
		for (String[] x : a) p.set(x[0], ev(x[1]));
		p.saveEx();
		return p;
	}

	protected MInvSecurity security(String value, String name, boolean bond, String face, Timestamp maturity) {
		MProduct pr = new MProduct(ctx, 0, null);
		pr.setAD_Org_ID(0);
		pr.setValue(value);
		pr.setName(name + " " + value);
		pr.setProductType(MProduct.PRODUCTTYPE_ExpenseType);
		pr.setM_Product_Category_ID(DB.getSQLValueEx(null, "SELECT MIN(M_Product_Category_ID) FROM M_Product_Category WHERE AD_Client_ID=?", client));
		pr.setC_TaxCategory_ID(DB.getSQLValueEx(null, "SELECT MIN(C_TaxCategory_ID) FROM C_TaxCategory WHERE AD_Client_ID=?", client));
		pr.setC_UOM_ID(100);
		pr.saveEx();
		MInvSecurity s = new MInvSecurity(ctx, 0, null);
		s.setAD_Org_ID(0);
		s.set("Value", value);
		s.set("Name", name);
		s.set("M_Product_ID", pr.get_ID());
		s.set("SecurityType", bond ? "B" : "S");
		if (bond) {
			s.set("FaceValue", n(face));
			s.set("CouponRate", n("10"));
			s.set("CouponMonths", 6);
			s.set("MaturityDate", maturity);
		}
		s.saveEx();
		return s;
	}

	protected void price(MInvSecurity s, Timestamp date, String v) {
		PO p = MTable.get(ctx, "INV_Price").getPO(0, null);
		p.setAD_Org_ID(0);
		p.set_ValueOfColumn("INV_Security_ID", s.get_ID());
		p.set_ValueOfColumn("PriceDate", date);
		p.set_ValueOfColumn("ClosePrice", n(v));
		p.saveEx();
	}

	protected MInvTrade trade(MInvPortfolio p, MInvSecurity s, String type, Timestamp date, Timestamp settle, String qty, String price, String fee, String tax, String interest) {
		MInvTrade t = new MInvTrade(ctx, 0, null);
		t.set("INV_Portfolio_ID", p.get_ID());
		t.set("INV_Security_ID", s.get_ID());
		t.set("TradeType", type);
		t.set("DateAcct", date);
		t.set("DateSettle", settle);
		t.set("Qty", n(qty));
		t.set("Price", n(price));
		t.set("FeeAmt", n(fee));
		t.set("TaxAmt", n(tax));
		t.set("InterestAmt", n(interest));
		t.saveEx();
		return t;
	}

	protected MInvEvent event(MInvPortfolio p, MInvSecurity s, String type, Timestamp date, Timestamp settle, String col, String value) {
		MInvEvent e = new MInvEvent(ctx, 0, null);
		e.set("INV_Portfolio_ID", p.get_ID());
		e.set("INV_Security_ID", s.get_ID());
		e.set("EventType", type);
		e.set("DateAcct", date);
		e.set("DateSettle", settle);
		e.set(col, n(value));
		e.saveEx();
		return e;
	}

	protected MInvPeriodEnd periodEnd(MInvPortfolio p, String type, Timestamp date) {
		MInvPeriodEnd e = new MInvPeriodEnd(ctx, 0, null);
		e.set("INV_Portfolio_ID", p.get_ID());
		e.set("PeriodEndType", type);
		e.set("DateAcct", date);
		e.saveEx();
		return e;
	}

	/** Chạy hành động trong giao dịch DB riêng, trả về thông báo lỗi hoặc null */
	protected String act(InvDoc doc, String action) throws Exception {
		if (doc.is_Changed()) doc.saveEx();
		String trx = Trx.createTrxName("INV");
		Trx t = Trx.get(trx, true);
		try {
			InvDoc d = (InvDoc) MTable.get(ctx, doc.get_TableName()).getPO(doc.get_ID(), trx);
			d.setDocAction(action);
			boolean ok = d.processIt(action);
			if (!ok) {
				t.rollback();
				return d.getProcessMsg() == null ? "thất bại" : d.getProcessMsg();
			}
			d.saveEx();
			t.commit(true);
		} finally {
			t.close();
		}
		doc.load(null);
		return null;
	}

	protected void ok(InvDoc doc) throws Exception {
		String e = act(doc, DocAction.ACTION_Complete);
		if (e != null || !"CO".equals(doc.getDocStatus())) throw new IllegalStateException(doc.getDocumentNo() + ": " + e + " / " + doc.getDocStatus());
		if (!"Y".equals(DB.getSQLValueStringEx(null, "SELECT Posted FROM " + doc.get_TableName() + " WHERE " + doc.get_TableName() + "_ID=?", doc.get_ID())))
			throw new IllegalStateException(doc.getDocumentNo() + ": chưa ghi sổ");
		say("Hoàn tất " + doc.getDocumentNo());
	}
}
