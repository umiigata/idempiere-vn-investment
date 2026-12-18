package vn.invest.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.Properties;

import org.compiere.util.DB;

/** Chứng từ mua, bán, đáo hạn, số dư đầu. Ghi nhận theo ngày khớp lệnh. Số dư đầu không ghi sổ cái. */
public class MInvTrade extends InvDoc {
	private static final long serialVersionUID = 1L;
	public static final String Table_Name = "INV_Trade", DOCBASETYPE = "IVT";
	public static final String TYPE_Buy = "B", TYPE_Sell = "S", TYPE_Maturity = "M", TYPE_Opening = "O";

	public MInvTrade(Properties ctx, int id, String trx) { super(ctx, id, trx); }
	public MInvTrade(Properties ctx, ResultSet rs, String trx) { super(ctx, rs, trx); }
	@Override protected String tableName() { return Table_Name; }
	@Override public String docBaseType() { return DOCBASETYPE; }

	public MInvSecurity security() { return new MInvSecurity(getCtx(), id("INV_Security_ID"), get_TrxName()); }
	public boolean isBuy() { return TYPE_Buy.equals(str("TradeType")); }
	public boolean isOpening() { return TYPE_Opening.equals(str("TradeType")); }

	@Override
	protected void calculate() {
		MInvSecurity s = security();
		MInvPortfolio p = portfolio();
		BigDecimal qty = amt("Qty"), price = amt("Price"), interest = amt("InterestAmt");
		BigDecimal fees = amt("FeeAmt").add(amt("TaxAmt"));
		require(qty.signum() > 0, "Số lượng phải lớn hơn 0");
		require(price.signum() >= 0 && interest.signum() >= 0 && amt("FeeAmt").signum() >= 0 && amt("TaxAmt").signum() >= 0, "Giá, lãi, phí, thuế không được âm");
		require(s.isBond() || interest.signum() == 0, "Chỉ trái phiếu mới có lãi dồn tích");
		require(p.isTrading() || s.isBond(), "Danh mục nắm giữ đến đáo hạn chỉ nhận trái phiếu");
		require(!date("DateSettle").before(getDateAcct()), "Ngày thanh toán không được trước ngày giao dịch");
		requireChronological(s.get_ID()); // trước mọi kiểm tra khác: ghi lùi ngày làm sai giá vốn của các chứng từ sau
		checkProposal();
		if (TYPE_Maturity.equals(str("TradeType"))) {
			require(s.isBond() && !getDateAcct().before(s.date("MaturityDate")), "Chưa đến ngày đáo hạn");
			price = s.amt("FaceValue");
			set("Price", price);
		}
		require(price.signum() > 0, "Giá phải lớn hơn 0");
		BigDecimal gross = round(qty.multiply(price));
		set("GrossAmt", gross);
		if (!isOpening()) set("ProvisionAmt", zero());
		if (isOpening()) {
			require(fees.signum() == 0, "Số dư đầu không có phí, thuế");
			require(amt("ProvisionAmt").signum() >= 0 && (p.isTrading() || amt("ProvisionAmt").signum() == 0), "Dự phòng đầu kỳ không hợp lệ");
			require(Holding.at(p.get_ID(), s.get_ID(), getDateAcct(), get_TrxName()).qty.signum() == 0, "Mã đã có số lượng trong danh mục");
			set("CostAmt", gross);
			set("PurchasedInterestAmt", interest);
			set("AccruedInterestAmt", zero());
			set("GainLossAmt", zero());
			set("NetAmt", zero());
		} else if (isBuy()) {
			BigDecimal limit = p.amt("MaxAmt");
			if (limit.signum() > 0) {
				BigDecimal now = DB.getSQLValueBDEx(get_TrxName(), "SELECT COALESCE(SUM(CostAmt),0) FROM INV_Movement WHERE INV_Portfolio_ID=?", p.get_ID());
				require(now.add(gross).compareTo(limit) <= 0, "Vượt hạn mức danh mục: đang giữ " + now.toBigInteger() + ", mua thêm " + gross.toBigInteger() + ", hạn mức " + limit.toBigInteger());
			}
			set("CostAmt", gross);
			set("PurchasedInterestAmt", interest);
			set("AccruedInterestAmt", zero());
			set("GainLossAmt", zero());
			set("NetAmt", gross.add(interest).add(fees));
			if (p.isCheckCash()) {
				BigDecimal cash = cashAvailable(p.id("C_BankAccount_ID"), getDateAcct());
				require(cash.compareTo(amt("NetAmt")) >= 0, "Tài khoản tại công ty chứng khoán không đủ tiền: còn " + cash.toBigInteger() + ", lệnh cần " + amt("NetAmt").toBigInteger()
						+ ". Chuyển thêm tiền vào tài khoản trước khi đặt lệnh");
			}
		} else {
			Holding h = Holding.at(p.get_ID(), s.get_ID(), getDateAcct(), get_TrxName());
			require(qty.compareTo(h.qty) <= 0, "Không đủ số lượng: đang giữ " + h.qty.stripTrailingZeros().toPlainString() + ", cần " + qty.stripTrailingZeros().toPlainString());
			BigDecimal cost = h.share(h.cost, qty, precision()), purchased = h.share(h.purchased, qty, precision()), accrued = h.share(h.accrued, qty, precision());
			set("CostAmt", cost);
			set("PurchasedInterestAmt", purchased);
			set("AccruedInterestAmt", accrued);
			set("GainLossAmt", gross.add(interest).subtract(cost).subtract(purchased).subtract(accrued));
			BigDecimal net = gross.add(interest).subtract(fees);
			require(net.signum() >= 0, "Phí và thuế lớn hơn tiền bán");
			set("NetAmt", net);
		}
	}

	/** Lệnh mua, bán phải nằm trong khung của phiếu đề xuất đã duyệt: cùng danh mục, mã, chiều, còn hiệu lực, đúng giá, chưa vượt số lượng. */
	private void checkProposal() {
		String type = str("TradeType");
		if (!isBuy() && !TYPE_Sell.equals(type)) {
			set("INV_Proposal_ID", null);
			return;
		}
		int id = id("INV_Proposal_ID");
		if (id <= 0) {
			require(!portfolio().isRequireProposal(), "Danh mục này yêu cầu phiếu đề xuất đầu tư đã duyệt");
			return;
		}
		MInvProposal x = new MInvProposal(getCtx(), id, get_TrxName());
		String no = x.getDocumentNo();
		require(STATUS_Completed.equals(x.getDocStatus()), "Phiếu đề xuất " + no + " chưa được duyệt hoặc đã đóng");
		require(x.id("INV_Portfolio_ID") == id("INV_Portfolio_ID") && x.id("INV_Security_ID") == id("INV_Security_ID") && type.equals(x.str("TradeType")),
				"Phiếu đề xuất " + no + " không cùng danh mục, mã hoặc chiều mua bán");
		require(!getDateAcct().before(x.getDateAcct()) && !getDateAcct().after(x.date("DateValid")), "Phiếu đề xuất " + no + " không còn hiệu lực vào ngày giao dịch");
		BigDecimal limit = x.amt("PriceLimit"), price = amt("Price");
		require(isBuy() ? price.compareTo(limit) <= 0 : price.compareTo(limit) >= 0,
				(isBuy() ? "Giá mua " + price.toBigInteger() + " cao hơn giá tối đa " : "Giá bán " + price.toBigInteger() + " thấp hơn giá tối thiểu ") + limit.toBigInteger() + " của phiếu " + no);
		BigDecimal left = x.amt("QtyMax").subtract(x.usedQty(get_ID()));
		require(amt("Qty").compareTo(left) <= 0, "Vượt khối lượng của phiếu " + no + ": còn được " + left.stripTrailingZeros().toPlainString());
	}

	@Override
	protected void writeMovements() {
		int s = id("INV_Security_ID");
		BigDecimal q = amt("Qty"), c = amt("CostAmt"), p = amt("PurchasedInterestAmt"), a = amt("AccruedInterestAmt");
		if (isBuy() || isOpening()) move(s, str("TradeType"), q, c, p, a, amt("ProvisionAmt"));
		else move(s, str("TradeType"), q.negate(), c.negate(), p.negate(), a.negate(), zero());
	}

	@Override protected BigDecimal cashAmt() { return isBuy() ? amt("NetAmt").negate() : amt("NetAmt"); }
	@Override protected Timestamp cashDate() { return date("DateSettle"); }
}
