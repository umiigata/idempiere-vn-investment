package vn.invest.model;

import java.io.File;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.Properties;

import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.*;
import org.compiere.process.DocAction;
import org.compiere.process.DocOptions;
import org.compiere.process.DocumentEngine;
import org.compiere.util.DB;
import org.compiere.util.Env;

/** Vòng đời chung của ba chứng từ đầu tư: Nháp -> Hoàn tất -> (Mở lại). */
public abstract class InvDoc extends InvPO implements DocAction, DocOptions {
	private static final long serialVersionUID = 1L;
	private String msg;
	protected void setProcessMsg(String m) { msg = m; }
	private boolean justPrepared;

	protected InvDoc(Properties ctx, int id, String trx) { super(ctx, id, trx); }
	protected InvDoc(Properties ctx, ResultSet rs, String trx) { super(ctx, rs, trx); }

	public abstract String docBaseType();
	/** Kiểm tra nghiệp vụ và tính các cột kết quả. Lỗi nghiệp vụ thì ném AdempiereException. */
	protected abstract void calculate();
	protected abstract void writeMovements();
	/** Số tiền thu (+) hoặc chi (-) qua công ty chứng khoán; 0 là không có. */
	protected abstract BigDecimal cashAmt();
	protected abstract Timestamp cashDate();

	private MInvPortfolio portfolio;
	public MInvPortfolio portfolio() {
		if (portfolio == null || portfolio.get_ID() != id("INV_Portfolio_ID"))
			portfolio = new MInvPortfolio(getCtx(), id("INV_Portfolio_ID"), get_TrxName());
		return portfolio;
	}

	public int currency() { return MClient.get(getCtx(), getAD_Client_ID()).getC_Currency_ID(); }

	/** VND không có số lẻ, dù cấu hình System đang để 2. */
	public int precision() {
		MCurrency c = MCurrency.get(getCtx(), currency());
		return "VND".equals(c.getISO_Code()) ? 0 : c.getStdPrecision();
	}

	/**
	 * Tiền dùng được để mua tại một ngày, giống "sức mua" của công ty chứng khoán: mọi khoản đã vào tới ngày đó,
	 * trừ mọi khoản chi đã ghi kể cả chi sau ngày đó (tiền của lệnh đã khớp bị giữ ngay, tới ngày thanh toán mới trừ).
	 * Tiền bán chưa về thì chưa dùng được. Không tính mua ký quỹ, ứng trước tiền bán.
	 */
	public BigDecimal cashAvailable(int bankAccount, Timestamp date) {
		BigDecimal pay = DB.getSQLValueBDEx(get_TrxName(), "SELECT COALESCE(SUM(CASE WHEN IsReceipt='Y' THEN PayAmt ELSE -PayAmt END),0) FROM C_Payment "
				+ "WHERE C_BankAccount_ID=? AND DocStatus IN ('CO','CL') AND (DateTrx<=? OR IsReceipt='N')", bankAccount, date);
		BigDecimal stmt = DB.getSQLValueBDEx(get_TrxName(), "SELECT COALESCE(SUM(l.StmtAmt),0) FROM C_BankStatementLine l JOIN C_BankStatement s ON s.C_BankStatement_ID=l.C_BankStatement_ID "
				+ "WHERE s.C_BankAccount_ID=? AND s.DocStatus IN ('CO','CL') AND l.C_Payment_ID IS NULL AND l.StatementLineDate<=?", bankAccount, date);
		return pay.add(stmt);
	}

	public BigDecimal round(BigDecimal v) { return v.setScale(precision(), java.math.RoundingMode.HALF_UP); }

	protected static void require(boolean ok, String message) {
		if (!ok) throw new AdempiereException(message);
	}

	/** Giá vốn phụ thuộc thứ tự thời gian nên không cho ghi lùi trước biến động đã có. */
	protected void requireChronological(int security) {
		Timestamp last = DB.getSQLValueTSEx(get_TrxName(),
				"SELECT MAX(DateAcct) FROM INV_Movement WHERE INV_Portfolio_ID=? AND INV_Security_ID=?", portfolio().get_ID(), security);
		require(last == null || !getDateAcct().before(last),
				"Mã " + new MInvSecurity(getCtx(), security, get_TrxName()).getValue() + " đã có biến động ngày "
						+ (last == null ? "" : last.toString().substring(0, 10)) + ", không thể ghi chứng từ có ngày sớm hơn");
	}

	protected void move(int security, String type, BigDecimal qty, BigDecimal cost, BigDecimal purchased, BigDecimal accrued, BigDecimal provision) {
		PO m = MTable.get(getCtx(), "INV_Movement").getPO(0, get_TrxName());
		m.setAD_Org_ID(getAD_Org_ID());
		m.set_ValueOfColumn("INV_Portfolio_ID", portfolio().get_ID());
		m.set_ValueOfColumn("INV_Security_ID", security);
		m.set_ValueOfColumn("DateAcct", getDateAcct());
		m.set_ValueOfColumn("MoveType", type);
		m.set_ValueOfColumn("AD_Table_ID", get_Table_ID());
		m.set_ValueOfColumn("Record_ID", get_ID());
		m.set_ValueOfColumn("Qty", qty);
		m.set_ValueOfColumn("CostAmt", cost);
		m.set_ValueOfColumn("PurchasedInterestAmt", purchased);
		m.set_ValueOfColumn("AccruedInterestAmt", accrued);
		m.set_ValueOfColumn("ProvisionAmt", provision);
		m.set_ValueOfColumn("Description", getDocumentNo());
		m.saveEx();
	}

	@Override
	protected boolean beforeSave(boolean newRecord) {
		if (id("INV_Portfolio_ID") > 0 && getAD_Org_ID() != portfolio().getAD_Org_ID())
			setAD_Org_ID(portfolio().getAD_Org_ID());
		if (id("C_DocType_ID") <= 0) {
			int dt = DB.getSQLValueEx(get_TrxName(), "SELECT MIN(C_DocType_ID) FROM C_DocType WHERE AD_Client_ID=? AND DocBaseType=? AND IsActive='Y'", getAD_Client_ID(), docBaseType());
			if (dt <= 0) {
				log.saveError("Error", "Chưa có loại chứng từ " + docBaseType());
				return false;
			}
			set("C_DocType_ID", dt);
		}
		return true;
	}

	@Override
	public boolean processIt(String action) throws Exception {
		msg = null;
		return new DocumentEngine(this, getDocStatus()).processIt(action, getDocAction());
	}

	@Override
	public String prepareIt() {
		msg = ModelValidationEngine.get().fireDocValidate(this, ModelValidator.TIMING_BEFORE_PREPARE);
		if (msg != null) return STATUS_Invalid;
		if (!MPeriod.isOpen(getCtx(), getDateAcct(), docBaseType(), getAD_Org_ID())) {
			msg = "@PeriodClosed@";
			return STATUS_Invalid;
		}
		try {
			// Khóa danh mục để hai người không cùng bán một lượng cổ phiếu
			DB.getSQLValueEx(get_TrxName(), "SELECT INV_Portfolio_ID FROM INV_Portfolio WHERE INV_Portfolio_ID=? FOR UPDATE", id("INV_Portfolio_ID"));
			calculate();
		} catch (AdempiereException e) {
			msg = e.getLocalizedMessage();
			return STATUS_Invalid;
		}
		msg = ModelValidationEngine.get().fireDocValidate(this, ModelValidator.TIMING_AFTER_PREPARE);
		if (msg != null) return STATUS_Invalid;
		justPrepared = true;
		if (!ACTION_Complete.equals(getDocAction())) setDocAction(ACTION_Complete);
		return STATUS_InProgress;
	}

	@Override
	public String completeIt() {
		if (!justPrepared) {
			String s = prepareIt();
			if (!STATUS_InProgress.equals(s)) return s;
		}
		justPrepared = false;
		msg = ModelValidationEngine.get().fireDocValidate(this, ModelValidator.TIMING_BEFORE_COMPLETE);
		if (msg != null) return STATUS_Invalid;
		writeMovements();
		createPayment();
		msg = ModelValidationEngine.get().fireDocValidate(this, ModelValidator.TIMING_AFTER_COMPLETE);
		if (msg != null) return STATUS_Invalid;
		set("Processed", true);
		setDocAction(ACTION_Close);
		return STATUS_Completed;
	}

	/**
	 * Tiền chứng khoán nằm trong tài khoản giao dịch tại công ty chứng khoán (tài khoản ngân hàng của danh mục).
	 * Công ty chứng khoán tự trừ, tự cộng vào ngày thanh toán, không ai phải duyệt chi lại: phiếu được hoàn tất ngay, ghi ngày thanh toán.
	 * Từ ngày khớp tới ngày thanh toán, khoản phải trả, phải thu nằm ở tài khoản bù trừ.
	 */
	private void createPayment() {
		BigDecimal cash = cashAmt();
		if (cash.signum() == 0) return;
		boolean receipt = cash.signum() > 0;
		MPayment p = new MPayment(getCtx(), 0, get_TrxName());
		p.setAD_Org_ID(getAD_Org_ID());
		p.setC_DocType_ID(receipt);
		p.setC_BankAccount_ID(portfolio().id("C_BankAccount_ID"));
		p.setC_BPartner_ID(portfolio().id("C_BPartner_ID"));
		p.setC_Charge_ID(portfolio().id("C_Charge_ID"));
		p.setTenderType(MPayment.TENDERTYPE_DirectDeposit);
		p.setAmount(currency(), cash.abs());
		p.setDateTrx(cashDate());
		p.setDateAcct(cashDate());
		p.setDescription("Đầu tư: " + getDocumentNo());
		p.saveEx();
		p.setDocAction(ACTION_Complete);
		if (!p.processIt(ACTION_Complete)) throw new AdempiereException("Không hoàn tất được phiếu thu/chi: " + p.getProcessMsg());
		p.saveEx();
		set("C_Payment_ID", p.get_ID());
	}

	@Override
	public boolean reActivateIt() {
		msg = ModelValidationEngine.get().fireDocValidate(this, ModelValidator.TIMING_BEFORE_REACTIVATE);
		if (msg != null) return false;
		MPeriod.testPeriodOpen(getCtx(), getDateAcct(), docBaseType(), getAD_Org_ID());
		DB.getSQLValueEx(get_TrxName(), "SELECT INV_Portfolio_ID FROM INV_Portfolio WHERE INV_Portfolio_ID=? FOR UPDATE", id("INV_Portfolio_ID"));
		int later = DB.getSQLValueEx(get_TrxName(), "SELECT COUNT(*) FROM INV_Movement l JOIN INV_Movement m ON (m.INV_Portfolio_ID=l.INV_Portfolio_ID AND m.INV_Security_ID=l.INV_Security_ID) "
				+ "WHERE m.AD_Table_ID=? AND m.Record_ID=? AND l.INV_Movement_ID>m.INV_Movement_ID AND NOT (l.AD_Table_ID=m.AD_Table_ID AND l.Record_ID=m.Record_ID)", get_Table_ID(), get_ID());
		if (later > 0) {
			msg = "Đã có chứng từ sau dùng số liệu này, phải mở lại chứng từ sau trước";
			return false;
		}
		int pay = id("C_Payment_ID");
		if (pay > 0) {
			MPayment p = new MPayment(getCtx(), pay, get_TrxName());
			boolean reversed = STATUS_Voided.equals(p.getDocStatus()) || STATUS_Reversed.equals(p.getDocStatus());
			if (p.isProcessed() && !reversed) {
				// Phiếu do plugin tự lập: đảo theo. Phiếu đã đối chiếu sổ phụ thì người dùng phải bỏ đối chiếu trước
				if (p.isReconciled()) {
					msg = "Phiếu thu/chi " + p.getDocumentNo() + " đã đối chiếu sổ phụ, phải bỏ đối chiếu trước";
					return false;
				}
				p.setDocAction(ACTION_Reverse_Correct);
				if (!p.processIt(ACTION_Reverse_Correct)) {
					msg = "Không đảo được phiếu thu/chi " + p.getDocumentNo() + ": " + p.getProcessMsg();
					return false;
				}
				p.saveEx();
				reversed = true;
			}
			set("C_Payment_ID", null);
			saveEx();
			if (!reversed) p.deleteEx(true);
		}
		DB.executeUpdateEx("DELETE FROM INV_Movement WHERE AD_Table_ID=? AND Record_ID=?", new Object[] { get_Table_ID(), get_ID() }, get_TrxName());
		MFactAcct.deleteEx(get_Table_ID(), get_ID(), get_TrxName());
		set("Posted", false);
		set("Processed", false);
		setDocAction(ACTION_Complete);
		msg = ModelValidationEngine.get().fireDocValidate(this, ModelValidator.TIMING_AFTER_REACTIVATE);
		return msg == null;
	}

	@Override
	public boolean voidIt() {
		if (STATUS_Completed.equals(getDocStatus())) {
			msg = "Chứng từ đã hoàn tất: mở lại trước khi hủy";
			return false;
		}
		set("Processed", true);
		setDocAction(ACTION_None);
		return true;
	}

	@Override public boolean closeIt() { setDocAction(ACTION_None); return true; }
	@Override public boolean reverseCorrectIt() { msg = "Dùng chức năng mở lại"; return false; }
	@Override public boolean reverseAccrualIt() { return reverseCorrectIt(); }
	@Override public boolean unlockIt() { set("Processing", false); return true; }
	@Override public boolean invalidateIt() { setDocAction(ACTION_Prepare); return true; }
	@Override public boolean approveIt() { return true; }
	@Override public boolean rejectIt() { return true; }

	@Override
	public int customizeValidActions(String docStatus, Object processing, String orderType, String isSOTrx, int AD_Table_ID, String[] docAction, String[] options, int index) {
		if (STATUS_Completed.equals(docStatus))
			options[index++] = ACTION_ReActivate;
		return index;
	}

	@Override public String getDocStatus() { return str("DocStatus"); }
	@Override public void setDocStatus(String s) { set("DocStatus", s); }
	@Override public String getDocAction() { return str("DocAction"); }
	public void setDocAction(String s) { set("DocAction", s); }
	@Override public String getDocumentNo() { return str("DocumentNo"); }
	public Timestamp getDateAcct() { return date("DateAcct"); }
	@Override public String getSummary() { return getDocumentNo(); }
	@Override public String getDocumentInfo() { return MDocType.get(getCtx(), id("C_DocType_ID")).getNameTrl() + " " + getDocumentNo(); }
	@Override public File createPDF() { return null; }
	@Override public String getProcessMsg() { return msg; }
	@Override public int getDoc_User_ID() { return getCreatedBy(); }
	@Override public int getC_Currency_ID() { return currency(); }
	@Override public BigDecimal getApprovalAmt() { return cashAmt().abs(); }
	protected static BigDecimal zero() { return Env.ZERO; }
}
