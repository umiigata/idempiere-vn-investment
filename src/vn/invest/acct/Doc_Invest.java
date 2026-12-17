package vn.invest.acct;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.ArrayList;

import org.adempiere.exceptions.AdempiereException;
import org.compiere.model.MAccount;
import org.compiere.model.MAcctSchema;
import org.compiere.model.MCharge;
import org.compiere.model.PO;
import org.compiere.util.Env;
import org.idempiere.acct.doc.Doc;
import org.idempiere.acct.doc.Fact;
import org.idempiere.acct.doc.FactLine;

import vn.invest.model.*;

/** Ghi sổ ba chứng từ đầu tư. Tài khoản lấy từ danh mục; tài khoản bù trừ lấy từ khoản phí (charge) của danh mục. */
public class Doc_Invest extends Doc {

	private InvDoc d;
	private MInvPortfolio p;
	private Fact fact;
	private MAcctSchema as;

	public Doc_Invest(MAcctSchema as, Class<?> cls, ResultSet rs, String base, String trx) {
		super(as, cls, rs, base, trx);
	}

	@Override
	protected String loadDocumentDetails() {
		d = (InvDoc) getPO();
		p = d.portfolio();
		setC_Currency_ID(d.currency());
		setDateDoc(d.getDateAcct());
		setDateAcct(d.getDateAcct());
		return null;
	}

	@Override public BigDecimal getBalance() { return Env.ZERO; }

	private MAccount acct(String col) {
		int ev = p.id(col);
		if (ev <= 0) throw new AdempiereException("Danh mục " + p.str("Value") + " chưa khai tài khoản " + col);
		return MAccount.get(getCtx(), getAD_Client_ID(), getAD_Org_ID(), as.get_ID(), ev, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, getTrxName());
	}

	private MAccount clearing() { return MCharge.getAccount(p.id("C_Charge_ID"), as); }

	/** Số dương ghi Nợ, số âm ghi Có. */
	private void post(MAccount a, BigDecimal amt, MInvSecurity s, BigDecimal qty, String text) {
		if (amt.signum() == 0) return;
		FactLine l = fact.createLine(null, a, getC_Currency_ID(), amt.signum() > 0 ? amt : null, amt.signum() < 0 ? amt.negate() : null);
		if (l == null) return;
		if (s.getM_Product_ID() > 0) l.setM_Product_ID(s.getM_Product_ID());
		l.setC_BPartner_ID(p.id("C_BPartner_ID"));
		if (qty != null) l.setQty(qty);
		l.setDescription(d.getDocumentNo() + " " + s.getValue() + " " + text);
	}

	@Override
	public ArrayList<Fact> createFacts(MAcctSchema schema) {
		as = schema;
		fact = new Fact(this, as, Fact.POST_Actual);
		if (d instanceof MInvTrade) trade((MInvTrade) d);
		else if (d instanceof MInvEvent) event((MInvEvent) d);
		else periodEnd((MInvPeriodEnd) d);
		ArrayList<Fact> facts = new ArrayList<>();
		facts.add(fact);
		return facts;
	}

	private void trade(MInvTrade t) {
		if (t.isOpening()) return; // số dư đầu đã nằm sẵn trên sổ cái
		MInvSecurity s = t.security();
		BigDecimal fees = t.amt("FeeAmt").add(t.amt("TaxAmt")), carrying = t.amt("CostAmt").add(t.amt("PurchasedInterestAmt"));
		if (t.isBuy()) {
			post(acct("AssetAcct_ID"), carrying, s, t.amt("Qty"), "mua");
			post(acct("FeeAcct_ID"), fees, s, null, "phí mua");
			post(clearing(), t.amt("NetAmt").negate(), s, null, "phải trả tiền mua");
		} else {
			BigDecimal gain = t.amt("GainLossAmt");
			post(clearing(), t.amt("NetAmt"), s, null, "phải thu tiền bán");
			post(acct("FeeAcct_ID"), fees, s, null, "phí và thuế bán");
			post(acct("AssetAcct_ID"), carrying.negate(), s, t.amt("Qty").negate(), "giá vốn bán");
			post(acct("InterestRecvAcct_ID"), t.amt("AccruedInterestAmt").negate(), s, null, "tất toán lãi dự thu");
			post(acct(gain.signum() >= 0 ? "GainAcct_ID" : "LossAcct_ID"), gain.negate(), s, null, gain.signum() >= 0 ? "lãi bán" : "lỗ bán");
		}
	}

	private void event(MInvEvent e) {
		MInvSecurity s = e.security();
		boolean coupon = MInvEvent.TYPE_Coupon.equals(e.str("EventType"));
		post(clearing(), e.amt("Amount"), s, null, coupon ? "phải thu coupon" : "phải thu cổ tức");
		post(acct("AssetAcct_ID"), e.amt("PriorAmt").add(e.amt("PurchasedInterestAmt")).negate(), s, null, "phần trước khi mua");
		post(acct("InterestRecvAcct_ID"), e.amt("AccruedInterestAmt").negate(), s, null, "tất toán lãi dự thu");
		post(acct(coupon ? "InterestAcct_ID" : "DividendAcct_ID"), e.amt("IncomeAmt").negate(), s, null, coupon ? "lãi trái phiếu" : "cổ tức");
	}

	private void periodEnd(MInvPeriodEnd e) {
		for (PO l : e.lines()) {
			MInvSecurity s = new MInvSecurity(getCtx(), l.get_ValueAsInt("INV_Security_ID"), getTrxName());
			if (e.isValuation()) {
				BigDecimal adj = (BigDecimal) l.get_Value("AdjustAmt");
				String text = adj.signum() > 0 ? "trích dự phòng" : "hoàn nhập dự phòng";
				post(acct("ProvExpenseAcct_ID"), adj, s, null, text);
				post(acct("ProvisionAcct_ID"), adj.negate(), s, null, text);
			} else {
				BigDecimal interest = (BigDecimal) l.get_Value("InterestAmt"), amort = (BigDecimal) l.get_Value("AmortAmt"), income = interest.add(amort);
				post(acct("InterestRecvAcct_ID"), interest, s, null, "lãi dự thu");
				post(acct("AssetAcct_ID"), amort, s, null, amort.signum() > 0 ? "phân bổ chiết khấu" : "phân bổ phụ trội");
				// Phụ trội phân bổ lớn hơn lãi danh nghĩa thì phần vượt vào chi phí tài chính
				post(acct(income.signum() >= 0 ? "InterestAcct_ID" : "LossAcct_ID"), income.negate(), s, null, "lãi trái phiếu");
			}
		}
	}
}
