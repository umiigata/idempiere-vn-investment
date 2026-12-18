package vn.invest.test;

import java.io.File;
import java.sql.Timestamp;

import org.compiere.model.*;
import org.compiere.print.PrintUtil;
import org.compiere.util.CacheMgt;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.KeyNamePair;

/** Tạo tenant trống để kiểm tra, đúng cách cửa sổ Initial Client Setup làm, cùng tài khoản và tài khoản ngân hàng mà plugin cần. */
public class TestTenant extends DemoData {
	static final int VN = 340, VND = 234;
	/** Tài khoản không có mã mặc định nên iDempiere không nạp từ tệp: số hiệu, tên, loại */
	static final String[][] ACCOUNTS = { { "1211", "Cổ phiếu", "A" }, { "1282", "Trái phiếu nắm giữ đến ngày đáo hạn", "A" }, { "1388", "Phải thu khác", "A" },
			{ "2291", "Dự phòng giảm giá chứng khoán kinh doanh", "A" }, { "5154", "Lãi bán chứng khoán", "R" }, { "5155", "Cổ tức được chia", "R" }, { "5156", "Lãi trái phiếu", "R" },
			{ "6354", "Lỗ bán chứng khoán", "E" }, { "6355", "Dự phòng giảm giá chứng khoán", "E" }, { "6356", "Phí giao dịch chứng khoán", "E" } };

	static void must(boolean ok, String m) { if (!ok) throw new IllegalStateException(m); }

	@Override protected void login() { systemLogin(); }

	@Override
	protected void run() throws Exception {
		String name = System.getProperty("inv.tenant");
		MSetup ms = new MSetup(ctx, 9999, false);
		must(ms.createClient(name, "CTM", "Công ty Mẫu", "MauAdmin", "MauUser", null, null, null, null, null, null, null, true), "createClient " + ms.getInfo());
		must(ms.createCalendar() > 0, "calendar");
		must(ms.createAccounting(new KeyNamePair(VND, "VND"), true, true, false, false, false, false, new File(System.getProperty("inv.accounts")), false, false), "accounting " + ms.getInfo());
		must(ms.createAndValidateDocumentTypes(), "doctypes " + ms.getInfo());
		must(ms.createEntities(VN, "Hà Nội", 0, VND, null, "Số 1 Đường Mẫu"), "entities " + ms.getInfo());
		client = ms.getAD_Client_ID();
		PrintUtil.setupPrintForm(client, null);
		CacheMgt.get().reset();
		Env.setContext(ctx, Env.AD_CLIENT_ID, client);
		MRole.getDefault(ctx, true);
		MYear y = new MYear(ctx, 0, null);
		y.setAD_Org_ID(0);
		y.setC_Calendar_ID(DB.getSQLValueEx(null, "SELECT C_Calendar_ID FROM C_Calendar WHERE AD_Client_ID=?", client));
		y.setFiscalYear("2026");
		if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM C_Year WHERE AD_Client_ID=? AND FiscalYear='2026'", client) == 0) {
			y.saveEx();
			must(y.createStdPeriods(null, Timestamp.valueOf("2026-01-01 00:00:00"), "MM/yyyy"), "kỳ 2026");
		}
		MAcctSchema as = new MAcctSchema(ctx, MAcctSchema.getClientAcctSchema(ctx, client)[0].get_ID(), null);
		as.setAutoPeriodControl(false);
		as.saveEx();
		DB.executeUpdateEx("UPDATE C_PeriodControl SET PeriodStatus='O', PeriodAction='N' WHERE AD_Client_ID=?", new Object[] { client }, null);
		int element = DB.getSQLValueEx(null, "SELECT C_Element_ID FROM C_AcctSchema_Element WHERE C_AcctSchema_ID=? AND ElementType='AC'", as.get_ID());
		for (String[] a : ACCOUNTS) {
			if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM C_ElementValue WHERE C_Element_ID=? AND Value=?", element, a[0]) > 0) continue;
			MElementValue e = new MElementValue(ctx, a[0], a[1], null, a[2], "N", false, false, null);
			e.setAD_Org_ID(0);
			e.setC_Element_ID(element);
			e.saveEx();
		}
		MBank b = new MBank(ctx, 0, null);
		b.setAD_Org_ID(0);
		b.setName("Ngân hàng Mẫu");
		b.setRoutingNo("MAU");
		b.saveEx();
		MBankAccount ba = new MBankAccount(ctx, 0, null);
		ba.setAD_Org_ID(DB.getSQLValueEx(null, "SELECT MIN(AD_Org_ID) FROM AD_Org WHERE AD_Client_ID=?", client));
		ba.setC_Bank_ID(b.get_ID());
		ba.setValue("MAU-VND");
		ba.setName("Tài khoản VND");
		ba.setAccountNo("0000000000");
		ba.setBankAccountType(MBankAccount.BANKACCOUNTTYPE_Checking);
		ba.setC_Currency_ID(VND);
		ba.saveEx();
		// Tài khoản tiền mở tại công ty chứng khoán: mọi lệnh mua bán trừ, cộng tiền ở đây
		MBankAccount ck = new MBankAccount(ctx, 0, null);
		ck.setAD_Org_ID(ba.getAD_Org_ID());
		ck.setC_Bank_ID(b.get_ID());
		ck.setValue("MAU-CK");
		ck.setName("Tài khoản chứng khoán");
		ck.setAccountNo("CK-0000");
		ck.setBankAccountType(MBankAccount.BANKACCOUNTTYPE_Checking);
		ck.setC_Currency_ID(VND);
		ck.saveEx();
		say("Đã tạo tenant " + name);
	}
}
