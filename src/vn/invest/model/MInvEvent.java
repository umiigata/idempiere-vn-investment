package vn.invest.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.Properties;

/** Sự kiện quyền: cổ tức tiền, cổ phiếu thưởng/tách, coupon trái phiếu. */
public class MInvEvent extends InvDoc {
	private static final long serialVersionUID = 1L;
	public static final String Table_Name = "INV_Event", DOCBASETYPE = "IVE";
	public static final String TYPE_CashDividend = "D", TYPE_StockDividend = "K", TYPE_Coupon = "C";

	public MInvEvent(Properties ctx, int id, String trx) { super(ctx, id, trx); }
	public MInvEvent(Properties ctx, ResultSet rs, String trx) { super(ctx, rs, trx); }
	@Override protected String tableName() { return Table_Name; }
	@Override public String docBaseType() { return DOCBASETYPE; }

	public MInvSecurity security() { return new MInvSecurity(getCtx(), id("INV_Security_ID"), get_TrxName()); }

	@Override
	protected void calculate() {
		MInvSecurity s = security();
		String type = str("EventType");
		requireChronological(s.get_ID());
		require(!date("DateSettle").before(getDateAcct()), "Ngày nhận tiền/cổ phiếu không được trước ngày ghi nhận");
		Holding now = Holding.at(portfolio().get_ID(), s.get_ID(), getDateAcct(), get_TrxName());
		BigDecimal entitled = amt("QtyEntitled");
		if (entitled.signum() == 0) entitled = now.qty;
		require(entitled.signum() > 0, "Không có số lượng hưởng quyền");
		set("QtyEntitled", entitled);
		BigDecimal prior = amt("PriorAmt"), amount = amt("Amount");
		set("QtyReceived", zero());
		set("PurchasedInterestAmt", zero());
		set("AccruedInterestAmt", zero());
		set("IncomeAmt", zero());
		if (TYPE_StockDividend.equals(type)) {
			require(!s.isBond(), "Cổ phiếu thưởng chỉ áp dụng cho cổ phiếu");
			require(now.qty.signum() > 0, "Không còn nắm giữ mã này");
			BigDecimal num = amt("RatioNew"), den = amt("RatioHeld");
			require(num.signum() > 0 && den.signum() > 0, "Cần nhập tỷ lệ: số cổ phiếu đang giữ và số nhận thêm");
			set("QtyReceived", entitled.multiply(num).divide(den, 0, RoundingMode.DOWN));
			require(amt("QtyReceived").signum() > 0, "Số cổ phiếu nhận thêm bằng 0");
			set("Amount", zero());
			set("PriorAmt", zero());
		} else if (TYPE_CashDividend.equals(type)) {
			require(!s.isBond(), "Cổ tức chỉ áp dụng cho cổ phiếu");
			if (amt("AmtPerUnit").signum() > 0) amount = round(entitled.multiply(amt("AmtPerUnit")));
			require(amount.signum() > 0, "Cần nhập cổ tức mỗi cổ phiếu hoặc tổng tiền");
			require(prior.signum() >= 0 && prior.compareTo(amount) <= 0 && prior.compareTo(now.cost) <= 0, "Phần cổ tức của giai đoạn trước khi mua không hợp lệ");
			set("Amount", amount);
			set("IncomeAmt", amount.subtract(prior));
		} else {
			require(s.isBond(), "Coupon chỉ áp dụng cho trái phiếu");
			require(prior.signum() == 0, "Lãi trước khi mua của trái phiếu được trừ tự động, không nhập tay");
			if (amount.signum() == 0) {
				int months = s.id("CouponMonths");
				require(months > 0 && s.amt("CouponRate").signum() > 0, "Cần nhập số tiền, hoặc khai lãi suất và kỳ trả lãi của trái phiếu");
				amount = round(entitled.multiply(s.amt("FaceValue")).multiply(s.amt("CouponRate")).multiply(BigDecimal.valueOf(months)).divide(BigDecimal.valueOf(1200), 10, RoundingMode.HALF_UP));
			}
			require(amount.signum() > 0, "Số tiền phải lớn hơn 0");
			BigDecimal purchased = now.purchased, accrued = now.accrued;
			// Dự thu theo ngày/365 có thể lệch nhẹ so với coupon theo tháng; lệch quá 5% là dấu hiệu nhập sai
			require(purchased.add(accrued).compareTo(amount.multiply(new BigDecimal("1.05"))) <= 0,
					"Coupon " + amount.toBigInteger() + " nhỏ hơn lãi đã ghi nhận " + purchased.add(accrued).toBigInteger());
			set("Amount", amount);
			set("PurchasedInterestAmt", purchased);
			set("AccruedInterestAmt", accrued);
			set("IncomeAmt", amount.subtract(purchased).subtract(accrued));
		}
	}

	@Override
	protected void writeMovements() {
		move(id("INV_Security_ID"), str("EventType"), amt("QtyReceived"), amt("PriorAmt").negate(),
				amt("PurchasedInterestAmt").negate(), amt("AccruedInterestAmt").negate(), zero());
	}

	@Override protected BigDecimal cashAmt() { return amt("Amount"); }
	@Override protected Timestamp cashDate() { return date("DateSettle"); }
}
