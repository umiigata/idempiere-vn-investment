package vn.invest.install;

import java.sql.Connection;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.compiere.Adempiere;
import org.compiere.model.*;
import org.compiere.util.CacheMgt;
import org.compiere.util.DB;
import org.compiere.util.Env;
import org.compiere.util.Util;
import org.compiere.wf.MWFNode;
import org.compiere.wf.MWFNodeNext;
import org.compiere.wf.MWorkflow;
import org.compiere.wf.MWorkflowAccess;
import org.eclipse.equinox.app.IApplication;
import org.eclipse.equinox.app.IApplicationContext;

/**
 * Tạo bảng, cửa sổ, menu và khai báo cho một tenant. Chạy lại được: phần đã có được bỏ qua.
 * Từ điển dùng chung cho cả database, nên phần phân quyền và khai báo chạy riêng cho từng tenant.
 * Tham số: -Dinv.db=(phải khớp DB đang nối) -Dinv.tenant=(tên tenant được dùng plugin)
 */
public class InstallApplication implements IApplication {

	static final String ET = "INVEST";
	static final int STRING = 10, AMOUNT = 12, KEY = 13, DATE = 15, DATETIME = 16, LIST = 17, TABLEDIR = 19, YESNO = 20, NUMBER = 22, BUTTON = 28, QTY = 29, SEARCH = 30, PRICE = 37, INT = 11, UUID = 200231;
	static final int REF_ACCOUNT = 331, REF_USER = 110;

	protected Properties ctx;
	/** Tenant đang cài */
	private int client;
	static final String[] DOC_TABLES = { "INV_Trade", "INV_Event", "INV_PeriodEnd", "INV_Proposal" };

	@Override public void stop() {}

	@Override
	public Object start(IApplicationContext c) throws Exception {
		try {
			connect();
			install();
			say("HOAN TAT");
		} catch (Throwable t) {
			t.printStackTrace();
			say("LOI " + t);
		}
		return EXIT_OK;
	}

	protected void connect() {
		Adempiere.startup(false);
		ctx = Env.getCtx();
		String db = DB.getSQLValueString(null, "SELECT current_database()");
		if (!db.equals(System.getProperty("inv.db"))) throw new IllegalStateException("Sai DB: " + db);
	}

	protected static void say(String s) { System.out.println("[INVEST] " + s); }

	protected void systemLogin() {
		Env.setContext(ctx, Env.AD_CLIENT_ID, 0);
		Env.setContext(ctx, Env.AD_ORG_ID, 0);
		Env.setContext(ctx, Env.AD_USER_ID, 100);
		Env.setContext(ctx, Env.AD_ROLE_ID, 0);
		Env.setContext(ctx, Env.LANGUAGE, "en_US");
		MRole.getDefault(ctx, true);
	}

	// ---------- Mô tả cột ----------
	/** flags: M bắt buộc, R chỉ đọc trên màn hình, I định danh, P cột cha, S cột tìm kiếm, H ẩn, N không sao chép */
	static class Col {
		String name, label, flags, def, logic;
		int ref, refValue, len;
		String listName, sql, valRule;
	}

	static Col c(String name, String label, int ref, int len, String flags, String def) {
		Col c = new Col();
		c.name = name; c.label = label; c.ref = ref; c.len = len; c.flags = flags; c.def = def;
		return c;
	}
	static Col amt(String name, String label, String flags) { return c(name, label, AMOUNT, 22, flags, "0"); }
	static Col dt(String name, String label, String flags, String def) { return c(name, label, DATE, 7, flags, def); }
	static Col fk(String name, String label, String flags) { return c(name, label, TABLEDIR, 22, flags, null); }
	static Col acct(String name, String label) {
		Col c = c(name, label, SEARCH, 22, "", null);
		c.refValue = REF_ACCOUNT;
		return c;
	}
	static Col list(String name, String label, String listName, String flags, String def) {
		Col c = c(name, label, LIST, 1, flags, def);
		c.listName = listName;
		return c;
	}
	static Col when(String logic, Col c) { c.logic = logic; return c; }
	/** Cột ảo: không có trong bảng thật, tính bằng câu SQL mỗi khi đọc */
	static Col virtual(Col c, String sql) { c.sql = sql; return c; }
	static Col yesNo(String name, String label, String def) { return c(name, label, YESNO, 1, "M", def); }

	static final String[][] LISTS = {
		{ "INV Loại chứng khoán", "S", "Cổ phiếu", "B", "Trái phiếu" },
		{ "INV Phân loại danh mục", "T", "Kinh doanh", "H", "Nắm giữ đến đáo hạn" },
		{ "INV Chiều đề xuất", "B", "Mua", "S", "Bán" },
		{ "INV Loại giao dịch", "B", "Mua", "S", "Bán", "M", "Đáo hạn trái phiếu", "O", "Số dư đầu (không ghi sổ)" },
		{ "INV Loại sự kiện", "D", "Cổ tức tiền", "K", "Cổ phiếu thưởng / cổ tức cổ phiếu", "C", "Coupon trái phiếu" },
		{ "INV Loại cuối kỳ", "V", "Đánh giá và dự phòng", "A", "Dự thu lãi và phân bổ" },
		{ "INV Loại biến động", "B", "Mua", "S", "Bán", "M", "Đáo hạn", "O", "Số dư đầu", "D", "Cổ tức tiền", "K", "Cổ phiếu thưởng", "C", "Coupon", "V", "Dự phòng", "A", "Dự thu lãi" },
	};

	static Col[] docCols(String docBaseType, Col... own) {
		List<Col> l = new ArrayList<>();
		l.add(fk("INV_Portfolio_ID", "Danh mục", "MS"));
		// Ô bắt buộc nhưng chỉ đọc: màn hình kiểm tra trước beforeSave nên phải có giá trị mặc định
		l.add(c("C_DocType_ID", "Loại chứng từ", TABLEDIR, 22, "MR",
				"@SQL=SELECT MIN(C_DocType_ID) FROM C_DocType WHERE AD_Client_ID=@#AD_Client_ID@ AND DocBaseType='" + docBaseType + "' AND IsActive='Y'"));
		l.add(c("DocumentNo", "Số chứng từ", STRING, 30, "MIS", null));
		for (Col c : own) l.add(c);
		l.add(c("Description", "Diễn giải", STRING, 255, "", null));
		l.add(c("DocStatus", "Trạng thái", LIST, 2, "MR", "DR"));
		l.get(l.size() - 1).refValue = 131;
		Col a = c("DocAction", "Xử lý chứng từ", BUTTON, 2, "M", "CO");
		a.refValue = 135;
		l.add(a);
		if (!docBaseType.equals("IVR")) { // phiếu đề xuất không ghi sổ
			Col p = c("Posted", "Ghi sổ", BUTTON, 1, "M", "N");
			p.refValue = 234;
			p.logic = "@Processed@=Y & @#ShowAcct@=Y";
			l.add(p);
		}
		l.add(c("Processed", "Đã xử lý", YESNO, 1, "MH", "N"));
		l.add(c("Processing", "Đang xử lý", YESNO, 1, "H", "N"));
		l.add(c("ProcessedOn", "Xử lý lúc", NUMBER, 20, "H", null));
		return l.toArray(new Col[0]);
	}

	static Col paymentCol() {
		Col c = c("C_Payment_ID", "Phiếu thu/chi", SEARCH, 22, "RN", null);
		return c;
	}

	void install() throws Exception {
		client = DB.getSQLValueEx(null, "SELECT AD_Client_ID FROM AD_Client WHERE Name=? AND AD_Client_ID>0", System.getProperty("inv.tenant"));
		if (client <= 0) throw new IllegalStateException("Không thấy tenant " + System.getProperty("inv.tenant"));
		systemLogin();
		if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM AD_EntityType WHERE EntityType=?", ET) == 0) {
			MEntityType e = new MEntityType(ctx, 0, null);
			e.setEntityType(ET);
			e.setName("Đầu tư tài chính");
			e.setVersion("1.0");
			e.saveEx();
		}
		for (String[] l : LISTS) list(l);
		docBaseType("IVT", "Đầu tư: giao dịch");
		docBaseType("IVE", "Đầu tư: sự kiện quyền");
		docBaseType("IVP", "Đầu tư: cuối kỳ");
		docBaseType("IVR", "Đầu tư: phiếu đề xuất");

		String bond = "@SecurityType@='B'";
		int tSec = table("INV_Security", "Mã chứng khoán", false, true,
				c("Value", "Mã", STRING, 40, "MIS", null), c("Name", "Tên", STRING, 120, "MIS", null),
				list("SecurityType", "Loại chứng khoán", "INV Loại chứng khoán", "MS", "S"),
				c("M_Product_ID", "Sản phẩm (chiều phân tích sổ cái)", SEARCH, 22, "", null),
				when(bond, amt("FaceValue", "Mệnh giá", "")),
				when(bond, c("CouponRate", "Lãi suất (%/năm)", NUMBER, 22, "", "0")),
				when(bond, c("CouponMonths", "Kỳ trả lãi (tháng)", INT, 10, "", "6")),
				when(bond, dt("IssueDate", "Ngày phát hành", "", null)),
				when(bond, dt("MaturityDate", "Ngày đáo hạn", "", null)));
		int tPort = table("INV_Portfolio", "Danh mục đầu tư", false, true,
				c("Value", "Mã", STRING, 40, "MIS", null), c("Name", "Tên", STRING, 120, "MIS", null),
				list("PortfolioClass", "Phân loại", "INV Phân loại danh mục", "MS", "T"),
				amt("MaxAmt", "Hạn mức giá vốn (0 = không giới hạn)", ""),
				c("C_BPartner_ID", "Công ty chứng khoán", SEARCH, 22, "M", null),
				fk("C_BankAccount_ID", BANK_LABEL, "M"),
				yesNo("IsCheckCash", "Chặn mua khi không đủ tiền", "Y"), yesNo("IsRequireProposal", "Mua bán phải theo phiếu đề xuất", "N"),
				fk("C_Charge_ID", "Khoản bù trừ thanh toán", "M"),
				acct("AssetAcct_ID", "TK chứng khoán (121/128)"), acct("FeeAcct_ID", "TK phí, thuế giao dịch (635)"),
				acct("GainAcct_ID", "TK lãi bán (515)"), acct("LossAcct_ID", "TK lỗ bán (635)"),
				acct("DividendAcct_ID", "TK cổ tức (515)"), acct("InterestAcct_ID", "TK lãi trái phiếu (515)"),
				acct("InterestRecvAcct_ID", "TK lãi dự thu (138)"),
				acct("ProvisionAcct_ID", "TK dự phòng (2291)"), acct("ProvExpenseAcct_ID", "TK chi phí dự phòng (635)"));
		int tPrice = table("INV_Price", "Giá thị trường", false, true,
				fk("INV_Security_ID", "Mã chứng khoán", "MPI"), dt("PriceDate", "Ngày", "MIS", "@#Date@"),
				c("ClosePrice", "Giá đóng cửa", PRICE, 22, "M", null));
		int tProp = table("INV_Proposal", "Phiếu đề xuất đầu tư", true, true, docCols("IVR",
				list("TradeType", "Mua hay bán", "INV Chiều đề xuất", "MS", "B"),
				fk("INV_Security_ID", "Mã chứng khoán", "MS"),
				dt("DateAcct", "Ngày đề xuất", "MS", "@#Date@"), dt("DateValid", "Hiệu lực đến", "M", null),
				c("QtyMax", "Khối lượng tối đa", QTY, 22, "M", null),
				c("PriceLimit", "Giá giới hạn (mua: tối đa, bán: tối thiểu)", PRICE, 22, "M", null),
				amt("AmtMax", "Số tiền tối đa", "MR"),
				virtual(c("QtyUsed", "Đã khớp", QTY, 22, "R", null),
						"(SELECT COALESCE(SUM(t.Qty),0) FROM INV_Trade t WHERE t.INV_Proposal_ID=INV_Proposal.INV_Proposal_ID AND t.DocStatus IN ('CO','CL'))")));
		Col prop = c("INV_Proposal_ID", "Phiếu đề xuất", TABLEDIR, 22, "", null);
		prop.logic = "@TradeType@='B' | @TradeType@='S'";
		prop.valRule = "INV_Proposal.DocStatus='CO' AND INV_Proposal.INV_Portfolio_ID=@INV_Portfolio_ID@ AND INV_Proposal.INV_Security_ID=@INV_Security_ID@ AND INV_Proposal.TradeType='@TradeType@'";
		int tTrade = table("INV_Trade", "Giao dịch đầu tư", true, true, docCols("IVT",
				list("TradeType", "Loại giao dịch", "INV Loại giao dịch", "MS", "B"),
				fk("INV_Security_ID", "Mã chứng khoán", "MS"), prop,
				dt("DateAcct", "Ngày giao dịch", "MS", "@#Date@"), dt("DateSettle", "Ngày thanh toán", "M", "@#Date@"),
				c("Qty", "Số lượng", QTY, 22, "M", null), c("Price", "Giá", PRICE, 22, "M", "0"),
				when("@TradeType@!'O'", amt("FeeAmt", "Phí giao dịch", "M")), when("@TradeType@!'O'", amt("TaxAmt", "Thuế", "M")),
				amt("InterestAmt", "Lãi dồn tích trong giá (trái phiếu)", "M"),
				when("@TradeType@='O'", amt("ProvisionAmt", "Dự phòng đã trích đầu kỳ", "M")),
				amt("GrossAmt", "Thành tiền", "MR"), amt("CostAmt", "Giá vốn", "MR"),
				amt("PurchasedInterestAmt", "Lãi trước khi mua", "MR"), amt("AccruedInterestAmt", "Lãi dự thu tất toán", "MR"),
				amt("GainLossAmt", "Lãi (+) / lỗ (-)", "MR"), amt("NetAmt", "Tiền thanh toán", "MR"), paymentCol()));
		int tEvent = table("INV_Event", "Sự kiện quyền", true, true, docCols("IVE",
				list("EventType", "Loại sự kiện", "INV Loại sự kiện", "MS", "D"),
				fk("INV_Security_ID", "Mã chứng khoán", "MS"),
				dt("DateAcct", "Ngày ghi nhận", "MS", "@#Date@"), dt("DateSettle", "Ngày nhận", "M", "@#Date@"),
				c("QtyEntitled", "Số lượng hưởng quyền (0 = đang giữ)", QTY, 22, "M", "0"),
				when("@EventType@='D'", c("AmtPerUnit", "Cổ tức mỗi cổ phiếu", PRICE, 22, "", "0")),
				when("@EventType@='K'", c("RatioHeld", "Tỷ lệ: số đang giữ", NUMBER, 22, "", "0")),
				when("@EventType@='K'", c("RatioNew", "Tỷ lệ: số nhận thêm", NUMBER, 22, "", "0")),
				when("@EventType@!'K'", amt("Amount", "Số tiền (0 = tự tính)", "M")),
				when("@EventType@='D'", amt("PriorAmt", "Phần của giai đoạn trước khi mua", "M")),
				when("@EventType@='K'", c("QtyReceived", "Số cổ phiếu nhận thêm", QTY, 22, "MR", "0")),
				amt("PurchasedInterestAmt", "Lãi trước khi mua", "MR"), amt("AccruedInterestAmt", "Lãi dự thu tất toán", "MR"),
				amt("IncomeAmt", "Thu nhập trong kỳ", "MR"), paymentCol()));
		int tEnd = table("INV_PeriodEnd", "Xử lý cuối kỳ", true, true, docCols("IVP",
				list("PeriodEndType", "Loại xử lý", "INV Loại cuối kỳ", "MS", "V"),
				dt("DateAcct", "Ngày", "MS", "@#Date@"), amt("TotalAmt", "Tổng điều chỉnh", "MR")));
		int tLine = table("INV_PeriodEndLine", "Chi tiết cuối kỳ", false, true,
				fk("INV_PeriodEnd_ID", "Xử lý cuối kỳ", "MP"), c("Line", "Dòng", INT, 10, "MI", "0"),
				fk("INV_Security_ID", "Mã chứng khoán", "M"), c("Qty", "Số lượng", QTY, 22, "M", "0"),
				amt("CostAmt", "Giá gốc", "M"), c("MarketPrice", "Giá thị trường", PRICE, 22, "M", "0"), dt("PriceDate", "Ngày giá", "", null),
				amt("MarketAmt", "Giá trị thị trường", "M"), amt("RequiredAmt", "Dự phòng cần có", "M"), amt("ExistingAmt", "Dự phòng đã có", "M"),
				amt("AdjustAmt", "Trích (+) / hoàn nhập (-)", "M"), amt("InterestAmt", "Lãi dự thu", "M"), amt("AmortAmt", "Phân bổ chiết khấu (+) / phụ trội (-)", "M"));
		int tMove = table("INV_Movement", "Sổ biến động", false, true,
				fk("INV_Portfolio_ID", "Danh mục", "MP"), fk("INV_Security_ID", "Mã chứng khoán", "M"),
				dt("DateAcct", "Ngày", "M", null), list("MoveType", "Loại", "INV Loại biến động", "M", null),
				c("Qty", "Số lượng", QTY, 22, "M", "0"), amt("CostAmt", "Giá gốc", "M"), amt("PurchasedInterestAmt", "Lãi trước khi mua", "M"),
				amt("AccruedInterestAmt", "Lãi dự thu", "M"), amt("ProvisionAmt", "Dự phòng", "M"),
				c("Description", "Chứng từ", STRING, 255, "", null), fk("AD_Table_ID", "Bảng nguồn", "MH"), c("Record_ID", "Bản ghi nguồn", INT, 22, "MH", null));
		int tHold = table("INV_Holding_v", "Đang nắm giữ", false, false,
				fk("INV_Portfolio_ID", "Danh mục", "P"), fk("INV_Security_ID", "Mã chứng khoán", ""), c("Qty", "Số lượng", QTY, 22, "", null),
				c("AvgCost", "Giá vốn bình quân", PRICE, 22, "", null), amt("CostAmt", "Giá gốc", ""), amt("PurchasedInterestAmt", "Lãi trước khi mua", ""),
				amt("AccruedInterestAmt", "Lãi dự thu", ""), amt("ProvisionAmt", "Dự phòng đã trích", ""), dt("PriceDate", "Ngày giá", "", null),
				c("MarketPrice", "Giá thị trường", PRICE, 22, "", null), amt("MarketAmt", "Giá trị thị trường", ""), amt("GainLossAmt", "Lãi/lỗ chưa thực hiện", ""));

		int wTrade = window("Giao dịch đầu tư", "T", new int[] { tTrade }, "N");
		int wProp = window("Phiếu đề xuất đầu tư", "T", new int[] { tProp, tTrade }, "NY");
		int wEvent = window("Sự kiện quyền chứng khoán", "T", new int[] { tEvent }, "N");
		int wEnd = window("Đánh giá và dự thu cuối kỳ", "T", new int[] { tEnd, tLine }, "NY");
		int wPort = window("Danh mục đầu tư", "M", new int[] { tPort, tHold, tMove }, "NYY");
		int wSec = window("Mã chứng khoán và giá", "M", new int[] { tSec, tPrice }, "NN");
		menu(wProp, wPort, wTrade, wEvent, wEnd, wSec);
		relabel("INV_Portfolio", "C_BankAccount_ID", BANK_LABEL);
		CacheMgt.get().reset();
		tenant(new int[] { wTrade, wEvent, wEnd, wPort, wSec, wProp });
	}

	static final String BANK_LABEL = "Tài khoản tiền tại công ty chứng khoán";

	/** Bản 1.0 gọi ô này là "Tài khoản ngân hàng", dễ hiểu nhầm là tài khoản ngân hàng của công ty */
	void relabel(String table, String column, String label) {
		DB.executeUpdateEx("UPDATE AD_Column SET Name=? WHERE AD_Table_ID=(SELECT AD_Table_ID FROM AD_Table WHERE TableName=?) AND ColumnName=?", new Object[] { label, table, column }, null);
		String col = "(SELECT c.AD_Column_ID FROM AD_Column c JOIN AD_Table t ON t.AD_Table_ID=c.AD_Table_ID WHERE t.TableName=? AND c.ColumnName=?)";
		DB.executeUpdateEx("UPDATE AD_Field SET Name=? WHERE AD_Column_ID=" + col, new Object[] { label, table, column }, null);
		// Người dùng tiếng Việt đọc nhãn ở bảng dịch, không ở bảng gốc
		DB.executeUpdateEx("UPDATE AD_Column_Trl SET Name=? WHERE AD_Column_ID=" + col, new Object[] { label, table, column }, null);
		DB.executeUpdateEx("UPDATE AD_Field_Trl SET Name=? WHERE AD_Field_ID IN (SELECT AD_Field_ID FROM AD_Field WHERE AD_Column_ID=" + col + ")", new Object[] { label, table, column }, null);
	}

	int valRule(String name, String code) {
		int id = DB.getSQLValueEx(null, "SELECT AD_Val_Rule_ID FROM AD_Val_Rule WHERE Name=?", name);
		if (id > 0) return id;
		MValRule r = new MValRule(ctx, 0, null);
		r.setName(name);
		r.setType("S");
		r.setCode(code);
		r.setEntityType(ET);
		r.saveEx();
		return r.get_ID();
	}

	// ---------- Từ điển ----------
	int ref(String name) { return DB.getSQLValueEx(null, "SELECT AD_Reference_ID FROM AD_Reference WHERE Name=?", name); }

	void list(String[] l) {
		int id = ref(l[0]);
		if (id <= 0) {
			X_AD_Reference r = new X_AD_Reference(ctx, 0, null);
			r.setName(l[0]);
			r.setValidationType("L");
			r.setEntityType(ET);
			r.saveEx();
			id = r.get_ID();
		}
		for (int i = 1; i < l.length; i += 2) refList(id, l[i], l[i + 1]);
	}

	void refList(int ref, String value, String name) {
		if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM AD_Ref_List WHERE AD_Reference_ID=? AND Value=?", ref, value) > 0) return;
		MRefList r = new MRefList(ctx, 0, null);
		r.setAD_Reference_ID(ref);
		r.setValue(value);
		r.setName(name);
		r.setEntityType(ET);
		r.saveEx();
	}

	void docBaseType(String value, String name) { refList(183, value, name); }

	int element(String column, String label) {
		int id = DB.getSQLValueEx(null, "SELECT AD_Element_ID FROM AD_Element WHERE UPPER(ColumnName)=UPPER(?)", column);
		if (id > 0) return id;
		M_Element e = new M_Element(ctx, 0, null);
		e.setColumnName(column);
		e.setName(label);
		e.setPrintName(label);
		e.setEntityType(ET);
		e.saveEx();
		return e.get_ID();
	}

	/** Nhãn tiếng Việt của từng cột, dùng khi tạo trường trên cửa sổ */
	private final java.util.Map<String, Col> specs = new java.util.HashMap<>();
	/** Thứ tự khai báo của từng cột: cột thêm ở bản sau vẫn hiện đúng chỗ trên màn hình */
	private final java.util.Map<String, Integer> order = new java.util.HashMap<>();

	int table(String name, String label, boolean document, boolean physical, Col... own) throws Exception {
		int id = DB.getSQLValueEx(null, "SELECT AD_Table_ID FROM AD_Table WHERE TableName=?", name);
		for (Col c : own) specs.put(name + "." + c.name, c);
		if (id <= 0) {
			MTable t = new MTable(ctx, 0, null);
			t.setTableName(name);
			t.setName(label);
			t.setAccessLevel("3");
			t.setEntityType(ET);
			t.setIsView(!physical);
			t.setIsDeleteable(physical && !name.equals("INV_Movement"));
			t.setIsHighVolume(document || name.equals("INV_Movement"));
			t.setIsChangeLog(document);
			t.saveEx();
			id = t.get_ID();
		}
		boolean exists = physical && DB.getSQLValueEx(null, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='adempiere' AND table_name=?", name.toLowerCase()) > 0;
		List<Col> all = new ArrayList<>();
		all.add(c(name + "_ID", label, KEY, 22, "MKH", null));
		Col client = c("AD_Client_ID", "Tenant", TABLEDIR, 22, "MXH", "@#AD_Client_ID@"), org = c("AD_Org_ID", "Đơn vị", TABLEDIR, 22, document ? "MXR" : "MX", "@#AD_Org_ID@");
		all.add(client);
		all.add(org);
		specs.put(name + ".AD_Org_ID", org);
		for (Col c : own) all.add(c);
		all.add(c("IsActive", "Hoạt động", YESNO, 1, "MH", "Y"));
		all.add(c("Created", "Tạo lúc", DATETIME, 7, "MXH", "SYSDATE"));
		Col cb = c("CreatedBy", "Người tạo", SEARCH, 22, "MXH", null), ub = c("UpdatedBy", "Người sửa", SEARCH, 22, "MXH", null);
		cb.refValue = ub.refValue = REF_USER;
		all.add(cb);
		all.add(c("Updated", "Sửa lúc", DATETIME, 7, "MXH", "SYSDATE"));
		all.add(ub);
		if (physical) all.add(c(name + "_UU", label + " UUID", UUID, 36, "H", null));
		int ident = 1;
		for (Col c : all) order.put(name + "." + c.name, order.size());
		for (Col c : all) {
			int n = c.flags.contains("I") ? ident++ : 0;
			if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM AD_Column WHERE AD_Table_ID=? AND ColumnName=?", id, c.name) > 0) {
				// Sửa hai lỗi của bản cài đầu tiên: thiếu mặc định loại chứng từ, và ba bảng dùng chung một quy trình
				MColumn old = MColumn.get(ctx, name, c.name);
				if (c.name.equals("C_DocType_ID") && Util.isEmpty(old.getDefaultValue())) {
					old = new MColumn(ctx, old.get_ID(), null);
					old.setDefaultValue(c.def);
					old.saveEx();
					say("Cập nhật mặc định " + name + "." + c.name);
				}
				if (c.name.equals("DocAction") && old.getAD_Process_ID() != docProcess(name)) {
					old = new MColumn(ctx, old.get_ID(), null);
					old.setAD_Process_ID(docProcess(name));
					old.saveEx();
					say("Tách quy trình cho " + name);
				}
				continue;
			}
			MColumn m = new MColumn(ctx, 0, null);
			m.setAD_Table_ID(id);
			m.setAD_Element_ID(element(c.name, c.label));
			m.setColumnName(c.name);
			m.setName(c.label);
			m.setVersion(Env.ONE);
			m.setEntityType(ET);
			m.setAD_Reference_ID(c.ref);
			if (c.listName != null) m.setAD_Reference_Value_ID(ref(c.listName));
			else if (c.refValue > 0) m.setAD_Reference_Value_ID(c.refValue);
			m.setFieldLength(c.len);
			m.setDefaultValue(c.def);
			m.setIsMandatory(physical && c.flags.contains("M"));
			m.setIsKey(c.flags.contains("K"));
			m.setIsParent(c.flags.contains("P"));
			m.setIsUpdateable(!c.flags.contains("X") && !c.flags.contains("K"));
			m.setIsSelectionColumn(c.flags.contains("S"));
			m.setIsIdentifier(n > 0);
			m.setSeqNo(n);
			m.setIsAllowCopy(!c.flags.contains("N"));
			if (c.name.equals("DocAction")) m.setAD_Process_ID(docProcess(name));
			if (c.ref == BUTTON) m.setIsToolbarButton("N");
			if (name.equals("INV_PeriodEndLine") && c.flags.contains("P")) m.setFKConstraintType("C");
			if (c.sql != null) m.setColumnSQL(c.sql);
			if (c.valRule != null) m.setAD_Val_Rule_ID(valRule(name + "." + c.name, c.valRule));
			m.saveEx();
			// Nâng cấp: bảng đã có từ bản trước thì thêm cột vào bảng thật
			if (exists && c.sql == null) {
				MTable t = new MTable(ctx, id, null);
				DB.executeUpdateEx("ALTER TABLE " + name + " ADD COLUMN " + m.getSQLDDL(), null);
				try (Connection cn = DB.getConnection()) {
					String fk = MColumn.getForeignKeyConstraint(cn.getMetaData(), t, m);
					if (fk != null && fk.length() > 0) DB.executeUpdateEx("ALTER TABLE " + name + " ADD " + fk, null);
				}
				say("Thêm cột " + name + "." + c.name);
				// Danh mục có từ bản 1.0 giữ cách chạy cũ: tiền của nó có thể vào bằng bút toán (số dư đầu), máy không tính được
				if (c.name.equals("IsCheckCash")) DB.executeUpdateEx("UPDATE " + name + " SET IsCheckCash='N'", null);
			}
		}
		if (!physical) createView();
		else if (!exists) {
			MTable t = new MTable(ctx, id, null);
			DB.executeUpdateEx(t.getSQLCreate(), null);
			try (Connection cn = DB.getConnection()) {
				for (MColumn m : t.getColumns(true)) {
					String fk = MColumn.getForeignKeyConstraint(cn.getMetaData(), t, m);
					if (fk != null && fk.length() > 0) DB.executeUpdateEx("ALTER TABLE " + name + " ADD " + fk, null);
				}
			}
			if (name.equals("INV_Price")) DB.executeUpdateEx("CREATE UNIQUE INDEX inv_price_day ON INV_Price(INV_Security_ID,PriceDate)", null);
			if (name.equals("INV_Security") || name.equals("INV_Portfolio")) DB.executeUpdateEx("CREATE UNIQUE INDEX " + name + "_value ON " + name + "(AD_Client_ID,Value)", null);
			if (name.equals("INV_Movement")) {
				DB.executeUpdateEx("CREATE INDEX inv_movement_hold ON INV_Movement(INV_Portfolio_ID,INV_Security_ID,DateAcct)", null);
				DB.executeUpdateEx("CREATE INDEX inv_movement_doc ON INV_Movement(AD_Table_ID,Record_ID)", null);
			}
			say("Tạo bảng " + name);
		}
		CacheMgt.get().reset();
		return id;
	}

	void createView() {
		DB.executeUpdateEx("CREATE OR REPLACE VIEW INV_Holding_v AS SELECT h.*, p.PriceDate, p.ClosePrice AS MarketPrice, h.Qty*p.ClosePrice AS MarketAmt, "
				+ "h.Qty*p.ClosePrice-h.CostAmt-h.PurchasedInterestAmt AS GainLossAmt FROM (SELECT MIN(INV_Movement_ID) AS INV_Holding_v_ID, AD_Client_ID, AD_Org_ID, 'Y'::char(1) AS IsActive, "
				+ "MIN(Created) AS Created, MIN(CreatedBy) AS CreatedBy, MAX(Updated) AS Updated, MIN(UpdatedBy) AS UpdatedBy, INV_Portfolio_ID, INV_Security_ID, SUM(Qty) AS Qty, "
				+ "CASE WHEN SUM(Qty)=0 THEN 0 ELSE ROUND(SUM(CostAmt)/SUM(Qty),2) END AS AvgCost, SUM(CostAmt) AS CostAmt, SUM(PurchasedInterestAmt) AS PurchasedInterestAmt, "
				+ "SUM(AccruedInterestAmt) AS AccruedInterestAmt, SUM(ProvisionAmt) AS ProvisionAmt FROM INV_Movement GROUP BY AD_Client_ID,AD_Org_ID,INV_Portfolio_ID,INV_Security_ID) h "
				+ "LEFT JOIN LATERAL (SELECT PriceDate,ClosePrice FROM INV_Price x WHERE x.INV_Security_ID=h.INV_Security_ID AND x.IsActive='Y' ORDER BY PriceDate DESC LIMIT 1) p ON true", null);
	}

	/** Mỗi bảng một quy trình: quy trình mở chứng từ theo bảng khai trong nó, dùng chung thì sẽ xử lý nhầm chứng từ của bảng khác có cùng ID.
	 *  Quy trình chuẩn Start -> (Auto | Prepare -> Complete) cho nút xử lý chứng từ */
	int docProcess(String table) {
		String value = table.equals("INV_Trade") ? "INV_Doc_Process" : table + "_Process";
		int processId = DB.getSQLValueEx(null, "SELECT AD_Process_ID FROM AD_Process WHERE Value=?", value);
		if (processId > 0) return processId;
		String name = "Xử lý chứng từ đầu tư" + (table.equals("INV_Trade") ? "" : " (" + table.substring(4) + ")");
		MWorkflow wf = new MWorkflow(ctx, 0, null);
		wf.setValue(value);
		wf.setName(name);
		wf.setAccessLevel("3");
		wf.setAuthor("idempiere-vn-investment");
		wf.setEntityType(ET);
		wf.setWorkflowType("P");
		wf.setAD_Table_ID(DB.getSQLValueEx(null, "SELECT AD_Table_ID FROM AD_Table WHERE TableName=?", table));
		wf.setPublishStatus("R");
		wf.saveEx();
		MWFNode start = node(wf, "(Start)", MWFNode.ACTION_WaitSleep, null), auto = node(wf, "(DocAuto)", MWFNode.ACTION_DocumentAction, "--"),
				prepare = node(wf, "(DocPrepare)", MWFNode.ACTION_DocumentAction, "PR"), complete = node(wf, "(DocComplete)", MWFNode.ACTION_DocumentAction, "CO");
		next(start, prepare, 10, true);
		next(start, auto, 100, false);
		next(prepare, complete, 100, false);
		wf = new MWorkflow(ctx, wf.get_ID(), null);
		wf.setAD_WF_Node_ID(start.get_ID());
		wf.setIsValid(true);
		wf.saveEx();
		MProcess p = new MProcess(ctx, 0, null);
		p.setValue(value);
		p.setName(name);
		p.setAccessLevel("3");
		p.setEntityType(ET);
		p.setAD_Workflow_ID(wf.get_ID());
		p.saveEx();
		onlyThisTenant("AD_Process", p.get_ID());
		onlyThisTenant("AD_Workflow", wf.get_ID());
		return p.get_ID();
	}

	MWFNode node(MWorkflow wf, String name, String action, String docAction) {
		MWFNode n = new MWFNode(wf, name, name);
		n.setAction(action);
		if (docAction != null) n.setDocAction(docAction);
		n.setEntityType(ET);
		n.saveEx();
		return n;
	}

	void next(MWFNode from, MWFNode to, int seq, boolean user) {
		MWFNodeNext n = new MWFNodeNext(from, to.get_ID());
		n.setSeqNo(seq);
		n.setIsStdUserWorkflow(user);
		n.setEntityType(ET);
		n.saveEx();
	}

	int window(String name, String type, int[] tables, String readOnly) {
		int id = DB.getSQLValueEx(null, "SELECT AD_Window_ID FROM AD_Window WHERE Name=? AND EntityType=?", name, ET);
		MWindow w = new MWindow(ctx, Math.max(id, 0), null);
		if (id <= 0) {
			w.setName(name);
			w.setWindowType(type);
			w.setEntityType(ET);
			w.saveEx();
			onlyThisTenant("AD_Window", w.get_ID());
		}
		for (int i = 0; i < tables.length; i++) {
			int tabId = DB.getSQLValueEx(null, "SELECT AD_Tab_ID FROM AD_Tab WHERE AD_Window_ID=? AND AD_Table_ID=?", w.get_ID(), tables[i]);
			MTable t = new MTable(ctx, tables[i], null);
			boolean ro = readOnly.charAt(i) == 'Y';
			MTab tab = new MTab(ctx, Math.max(tabId, 0), null);
			if (tabId <= 0) {
				tab = new MTab(w);
				tab.setAD_Table_ID(t.get_ID());
				tab.setName(t.getName());
				tab.setSeqNo((i + 1) * 10);
				tab.setTabLevel(i == 0 ? 0 : 1);
				tab.setIsSingleRow(i == 0);
				tab.setIsReadOnly(ro);
				tab.setIsInsertRecord(!ro);
				tab.setEntityType(ET);
				// Bảng con không có cột đánh dấu cha (ví dụ lệnh theo phiếu đề xuất) thì nối bằng cột khóa của bảng cha
				MTable parent = new MTable(ctx, tables[0], null);
				MColumn link = t.getColumn(parent.getTableName() + "_ID");
				if (i > 0 && link != null && !link.isParent()) tab.setAD_Column_ID(link.get_ID());
				if (t.getColumn("DateAcct") != null) tab.setOrderByClause(t.getTableName() + ".DateAcct DESC," + t.getTableName() + "." + t.getTableName() + "_ID DESC");
				if (t.getTableName().equals("INV_Price")) tab.setOrderByClause("INV_Price.PriceDate DESC");
				tab.saveEx();
			}
			fields(tab, t);
		}
		return w.get_ID();
	}

	void fields(MTab tab, MTable t) {
		// getColumns trả về theo bảng chữ cái; trên màn hình cần theo thứ tự khai báo
		MColumn[] columns = t.getColumns(true).clone();
		java.util.Arrays.sort(columns, java.util.Comparator.comparingInt((MColumn m) -> order.getOrDefault(t.getTableName() + "." + m.getColumnName(), Integer.MAX_VALUE))
				.thenComparingInt(MColumn::getAD_Column_ID));
		boolean added = false;
		for (MColumn m : columns) {
			if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM AD_Field WHERE AD_Tab_ID=? AND AD_Column_ID=?", tab.get_ID(), m.get_ID()) > 0) continue;
			if (m.isUUIDColumn() || m.getColumnName().startsWith("Created") || m.getColumnName().startsWith("Updated")) continue;
			Col c = specs.get(t.getTableName() + "." + m.getColumnName());
			MField f = new MField(tab);
			f.setAD_Column_ID(m.get_ID());
			f.setEntityType(ET);
			f.setName(c == null ? m.getName() : c.label);
			f.setIsCentrallyMaintained(false);
			boolean show = c != null && !c.flags.contains("H") && !(tab.getTabLevel() > 0 && m.isParent());
			f.setIsDisplayed(show);
			f.setIsDisplayedGrid(show);
			f.saveEx();
			added = true;
		}
		if (!added) return;
		// Xếp lại vị trí mọi trường, kể cả trường có từ bản trước
		int seq = 0, side = 0;
		for (MColumn m : columns) {
			int fid = DB.getSQLValueEx(null, "SELECT AD_Field_ID FROM AD_Field WHERE AD_Tab_ID=? AND AD_Column_ID=?", tab.get_ID(), m.get_ID());
			Col c = specs.get(t.getTableName() + "." + m.getColumnName());
			if (fid <= 0 || c == null || c.flags.contains("H") || (tab.getTabLevel() > 0 && m.isParent())) continue;
			MField f = new MField(ctx, fid, null);
			{
				boolean wide = m.getColumnName().equals("Description");
				if (wide) side = 0;
				f.setSeqNo(seq += 10);
				f.setSeqNoGrid(seq);
				f.setXPosition(side == 0 ? 1 : 4);
				f.setColumnSpan(wide ? 5 : 2);
				f.setIsReadOnly(c.flags.contains("R"));
				if (c.logic != null) f.setDisplayLogic(c.logic);
				side = wide ? 0 : 1 - side;
			}
			f.saveEx();
		}
	}

	void menu(int... windows) {
		int root = DB.getSQLValueEx(null, "SELECT AD_Menu_ID FROM AD_Menu WHERE EntityType=? AND IsSummary='Y'", ET);
		if (root <= 0) root = menuItem("Đầu tư tài chính", 0, 0, 999);
		int seq = 0;
		for (int w : windows)
			if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM AD_Menu WHERE AD_Window_ID=?", w) == 0)
				menuItem(new MWindow(ctx, w, null).getName(), w, root, seq++);
	}

	int menuItem(String name, int window, int parent, int seq) {
		MMenu m = new MMenu(ctx, 0, null);
		m.setName(name);
		m.setIsSummary(window == 0);
		m.setEntityType(ET);
		if (window > 0) {
			m.setAction(MMenu.ACTION_Window);
			m.setAD_Window_ID(window);
		}
		m.saveEx();
		DB.executeUpdateEx("UPDATE AD_TreeNodeMM SET Parent_ID=?, SeqNo=? WHERE AD_Tree_ID=10 AND Node_ID=?", new Object[] { parent, seq, m.get_ID() }, null);
		return m.get_ID();
	}

	// ---------- Tenant ----------
	/** iDempiere tự cấp quyền cho vai trò tự động của mọi tenant khi tạo cửa sổ, quy trình mới. Vừa tạo xong thì chỉ giữ quyền của tenant đang cài. */
	void onlyThisTenant(String table, int id) {
		DB.executeUpdateEx("DELETE FROM " + table + "_Access WHERE " + table + "_ID=? AND AD_Role_ID NOT IN (SELECT AD_Role_ID FROM AD_Role WHERE AD_Client_ID=?)", new Object[] { id, client }, null);
	}

	/** Cấp quyền cho vai trò tự động của tenant đang cài nếu chưa có. Không đụng vai trò phân quyền thủ công và không đụng tenant khác. */
	void grant(String table, int id) {
		for (int role : DB.getIDsEx(null, "SELECT r.AD_Role_ID FROM AD_Role r WHERE r.AD_Client_ID=? AND r.IsActive='Y' AND r.IsManual='N' AND NOT EXISTS (SELECT 1 FROM "
				+ table + "_Access a WHERE a.AD_Role_ID=r.AD_Role_ID AND a." + table + "_ID=?)", client, id)) {
			PO a = table.equals("AD_Window") ? new MWindowAccess(new MWindow(ctx, id, null), role)
					: table.equals("AD_Process") ? new MProcessAccess(new MProcess(ctx, id, null), role) : new MWorkflowAccess(new MWorkflow(ctx, id, null), role);
			a.saveEx();
		}
	}

	void tenant(int[] windows) {
		for (int w : windows) grant("AD_Window", w);
		for (String table : DOC_TABLES) {
			int p = docProcess(table);
			grant("AD_Process", p);
			grant("AD_Workflow", DB.getSQLValueEx(null, "SELECT AD_Workflow_ID FROM AD_Process WHERE AD_Process_ID=?", p));
		}
		Env.setContext(ctx, Env.AD_CLIENT_ID, client);
		String[][] types = { { "IVT", "Giao dịch đầu tư", "DTG" }, { "IVE", "Sự kiện quyền chứng khoán", "DTS" }, { "IVP", "Đầu tư cuối kỳ", "DTC" }, { "IVR", "Phiếu đề xuất đầu tư", "DXDT" } };
		int gl = DB.getSQLValueEx(null, "SELECT MIN(GL_Category_ID) FROM GL_Category WHERE AD_Client_ID=? AND IsDefault='Y'", client);
		for (String[] t : types) {
			if (DB.getSQLValueEx(null, "SELECT COUNT(*) FROM C_DocType WHERE AD_Client_ID=? AND DocBaseType=?", client, t[0]) == 0) {
				MSequence s = new MSequence(ctx, client, t[1], 1001, null);
				s.setPrefix(t[2] + "-");
				s.saveEx();
				MDocType d = new MDocType(ctx, t[0], t[1], null);
				d.setPrintName(t[1]);
				d.setGL_Category_ID(gl);
				d.setIsDocNoControlled(true);
				d.setDocNoSequence_ID(s.get_ID());
				d.saveEx();
			}
			for (int p : DB.getIDsEx(null, "SELECT C_Period_ID FROM C_Period p WHERE AD_Client_ID=? AND NOT EXISTS (SELECT 1 FROM C_PeriodControl c WHERE c.C_Period_ID=p.C_Period_ID AND c.DocBaseType=?)", client, t[0])) {
				// Mở/đóng theo trạng thái bút toán sổ cái của chính kỳ đó
				String status = DB.getSQLValueStringEx(null, "SELECT PeriodStatus FROM C_PeriodControl WHERE C_Period_ID=? AND DocBaseType='GLJ'", p);
				MPeriodControl pc = new MPeriodControl(ctx, client, p, t[0], null);
				pc.setPeriodStatus(status == null ? "N" : status);
				pc.setPeriodAction("N");
				pc.saveEx();
			}
		}
		CacheMgt.get().reset();
		say("Tenant " + System.getProperty("inv.tenant") + " sẵn sàng");
	}
}
