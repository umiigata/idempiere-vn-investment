package vn.invest.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.List;
import java.util.Properties;

import org.compiere.model.MTable;
import org.compiere.model.PO;
import org.compiere.model.Query;
import org.compiere.util.DB;
import org.compiere.util.TimeUtil;

/**
 * Chứng từ cuối kỳ: (V) trích/hoàn nhập dự phòng 2291, hoặc (A) dự thu lãi và phân bổ chiết khấu/phụ trội trái phiếu.
 * Các dòng luôn được tính lại khi chuẩn bị hoặc hoàn tất.
 */
public class MInvPeriodEnd extends InvDoc {
	private static final long serialVersionUID = 1L;
	public static final String Table_Name = "INV_PeriodEnd", DOCBASETYPE = "IVP";
	public static final String TYPE_Valuation = "V", TYPE_Accrual = "A";
	/** Giá cũ hơn số ngày này thì không dùng để tính dự phòng */
	static final int MAX_PRICE_AGE = 10;

	public MInvPeriodEnd(Properties ctx, int id, String trx) { super(ctx, id, trx); }
	public MInvPeriodEnd(Properties ctx, ResultSet rs, String trx) { super(ctx, rs, trx); }
	@Override protected String tableName() { return Table_Name; }
	@Override public String docBaseType() { return DOCBASETYPE; }

	public boolean isValuation() { return TYPE_Valuation.equals(str("PeriodEndType")); }

	public List<PO> lines() {
		return new Query(getCtx(), "INV_PeriodEndLine", "INV_PeriodEnd_ID=?", get_TrxName()).setParameters(get_ID()).setOrderBy("Line").list();
	}

	@Override
	protected void calculate() {
		MInvPortfolio p = portfolio();
		require(!isValuation() || p.isTrading(), "Dự phòng 2291 chỉ áp dụng cho danh mục kinh doanh");
		DB.executeUpdateEx("DELETE FROM INV_PeriodEndLine WHERE INV_PeriodEnd_ID=?", new Object[] { get_ID() }, get_TrxName());
		int no = 0;
		BigDecimal total = zero();
		for (int sid : DB.getIDsEx(get_TrxName(), "SELECT DISTINCT m.INV_Security_ID FROM INV_Movement m WHERE m.INV_Portfolio_ID=? AND m.DateAcct<=? ORDER BY 1", p.get_ID(), getDateAcct())) {
			MInvSecurity s = new MInvSecurity(getCtx(), sid, get_TrxName());
			Holding h = Holding.at(p.get_ID(), sid, getDateAcct(), get_TrxName());
			PO l = isValuation() ? valuationLine(s, h) : accrualLine(s, h);
			if (l == null) continue;
			requireChronological(sid);
			l.setAD_Org_ID(getAD_Org_ID());
			l.set_ValueOfColumn("INV_PeriodEnd_ID", get_ID());
			l.set_ValueOfColumn("INV_Security_ID", sid);
			l.set_ValueOfColumn("Line", no += 10);
			l.set_ValueOfColumn("Qty", h.qty);
			l.set_ValueOfColumn("CostAmt", h.cost.add(h.purchased));
			l.saveEx();
			total = total.add((BigDecimal) l.get_Value(isValuation() ? "AdjustAmt" : "InterestAmt")).add((BigDecimal) l.get_Value("AmortAmt"));
		}
		require(no > 0, "Không có mã nào cần xử lý tại ngày này");
		set("TotalAmt", total);
	}

	private PO line() {
		PO l = MTable.get(getCtx(), "INV_PeriodEndLine").getPO(0, get_TrxName());
		for (String c : new String[] { "MarketPrice", "MarketAmt", "RequiredAmt", "ExistingAmt", "AdjustAmt", "InterestAmt", "AmortAmt" })
			l.set_ValueOfColumn(c, zero());
		return l;
	}

	/** Dự phòng tính riêng từng mã, không bù trừ lãi của mã này cho lỗ của mã kia. */
	private PO valuationLine(MInvSecurity s, Holding h) {
		if (h.qty.signum() == 0 && h.provision.signum() == 0) return null;
		PO l = line();
		BigDecimal market = zero();
		if (h.qty.signum() > 0) {
			Object[] price = s.priceAt(getDateAcct());
			require(price != null, "Mã " + s.getValue() + " chưa có giá thị trường");
			require(TimeUtil.getDaysBetween((Timestamp) price[1], getDateAcct()) <= MAX_PRICE_AGE,
					"Giá của mã " + s.getValue() + " quá cũ (" + price[1].toString().substring(0, 10) + ")");
			market = round(h.qty.multiply((BigDecimal) price[0]));
			l.set_ValueOfColumn("MarketPrice", price[0]);
			l.set_ValueOfColumn("PriceDate", price[1]);
		}
		BigDecimal required = h.cost.add(h.purchased).subtract(market).max(zero());
		l.set_ValueOfColumn("MarketAmt", market);
		l.set_ValueOfColumn("RequiredAmt", required);
		l.set_ValueOfColumn("ExistingAmt", h.provision);
		l.set_ValueOfColumn("AdjustAmt", required.subtract(h.provision));
		return l;
	}

	/** Lãi theo ngày thực tế/365; chiết khấu, phụ trội phân bổ đường thẳng (chỉ danh mục nắm giữ đến đáo hạn). */
	private PO accrualLine(MInvSecurity s, Holding h) {
		if (!s.isBond() || h.qty.signum() <= 0) return null;
		PO l = line();
		BigDecimal face = s.amt("FaceValue");
		Timestamp maturity = s.date("MaturityDate");
		require(!getDateAcct().after(maturity), "Trái phiếu " + s.getValue() + " đã quá ngày đáo hạn, hãy dự thu đến đúng ngày đáo hạn rồi ghi giao dịch đáo hạn");
		l.set_ValueOfColumn("InterestAmt", round(h.interestQtyDays.multiply(face).multiply(s.amt("CouponRate")).divide(BigDecimal.valueOf(36500), 10, RoundingMode.HALF_UP)));
		if (!portfolio().isTrading()) {
			BigDecimal open = h.qty.multiply(face).subtract(h.cost);
			BigDecimal left = h.qty.multiply(BigDecimal.valueOf(TimeUtil.getDaysBetween(getDateAcct(), maturity)));
			BigDecimal all = h.amortQtyDays.add(left);
			if (all.signum() > 0)
				l.set_ValueOfColumn("AmortAmt", round(open.multiply(h.amortQtyDays).divide(all, 10, RoundingMode.HALF_UP)));
		}
		return l;
	}

	@Override
	protected void writeMovements() {
		for (PO l : lines()) {
			int s = l.get_ValueAsInt("INV_Security_ID");
			if (isValuation()) move(s, TYPE_Valuation, zero(), zero(), zero(), zero(), (BigDecimal) l.get_Value("AdjustAmt"));
			else move(s, TYPE_Accrual, zero(), (BigDecimal) l.get_Value("AmortAmt"), zero(), (BigDecimal) l.get_Value("InterestAmt"), zero());
		}
	}

	@Override protected BigDecimal cashAmt() { return zero(); }
	@Override protected Timestamp cashDate() { return getDateAcct(); }
}
