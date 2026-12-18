package vn.invest.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.Properties;

import org.compiere.model.MRole;
import org.compiere.util.DB;
import org.compiere.util.Env;

/**
 * Phiếu đề xuất đầu tư: cấp trên duyệt trước mã, chiều mua hoặc bán, khối lượng tối đa, giá giới hạn và thời hạn.
 * Chuyên viên chỉ được đặt lệnh trong khung này. Hoàn tất phiếu nghĩa là đã duyệt. Đóng phiếu là dừng, không dùng tiếp.
 * Phiếu không ghi sổ, không có tiền: tiền chỉ đi khi có lệnh khớp.
 */
public class MInvProposal extends InvDoc {
	private static final long serialVersionUID = 1L;
	public static final String Table_Name = "INV_Proposal", DOCBASETYPE = "IVR";

	public MInvProposal(Properties ctx, int id, String trx) { super(ctx, id, trx); }
	public MInvProposal(Properties ctx, ResultSet rs, String trx) { super(ctx, rs, trx); }
	@Override protected String tableName() { return Table_Name; }
	@Override public String docBaseType() { return DOCBASETYPE; }

	public boolean isBuy() { return MInvTrade.TYPE_Buy.equals(str("TradeType")); }

	/** Số lượng đã khớp theo phiếu này, không tính lệnh đang xét. */
	public BigDecimal usedQty(int exceptTrade) {
		return DB.getSQLValueBDEx(get_TrxName(), "SELECT COALESCE(SUM(Qty),0) FROM INV_Trade WHERE INV_Proposal_ID=? AND DocStatus IN ('CO','CL') AND INV_Trade_ID<>?", get_ID(), exceptTrade);
	}

	@Override
	protected void calculate() {
		MInvSecurity s = new MInvSecurity(getCtx(), id("INV_Security_ID"), get_TrxName());
		require(isBuy() || MInvTrade.TYPE_Sell.equals(str("TradeType")), "Phiếu đề xuất chỉ dùng cho mua hoặc bán");
		require(amt("QtyMax").signum() > 0, "Số lượng tối đa phải lớn hơn 0");
		require(amt("PriceLimit").signum() > 0, "Cần nhập giá giới hạn");
		require(date("DateValid") != null && !date("DateValid").before(getDateAcct()), "Hiệu lực đến phải từ ngày đề xuất trở đi");
		require(portfolio().isTrading() || s.isBond(), "Danh mục nắm giữ đến đáo hạn chỉ nhận trái phiếu");
		set("AmtMax", round(amt("QtyMax").multiply(amt("PriceLimit"))));
		// Hạn mức là chính sách: không duyệt một phiếu mua mà nếu mua hết sẽ vượt hạn mức
		BigDecimal limit = portfolio().amt("MaxAmt");
		if (isBuy() && limit.signum() > 0) {
			BigDecimal now = DB.getSQLValueBDEx(get_TrxName(), "SELECT COALESCE(SUM(CostAmt),0) FROM INV_Movement WHERE INV_Portfolio_ID=?", portfolio().get_ID());
			require(now.add(amt("AmtMax")).compareTo(limit) <= 0, "Phiếu đề xuất vượt hạn mức danh mục: đang giữ " + now.toBigInteger() + ", đề xuất tối đa "
					+ amt("AmtMax").toBigInteger() + ", hạn mức " + limit.toBigInteger());
		}
	}

	@Override
	protected boolean beforeSave(boolean newRecord) {
		set("AmtMax", round(amt("QtyMax").multiply(amt("PriceLimit")))); // người duyệt thấy ngay số tiền tối đa
		return super.beforeSave(newRecord);
	}

	/** Hoàn tất là duyệt. Người lập được Chuẩn bị (máy kiểm tra giúp), nhưng không tự duyệt, trừ vai trò được phép (Approve own Documents) */
	@Override
	public String completeIt() {
		if (getCreatedBy() == Env.getAD_User_ID(getCtx()) && !MRole.getDefault(getCtx(), false).isCanApproveOwnDoc()) {
			setProcessMsg("Người lập không được tự duyệt phiếu đề xuất của mình");
			return STATUS_Invalid;
		}
		return super.completeIt();
	}

	@Override protected void writeMovements() {}
	@Override protected BigDecimal cashAmt() { return zero(); }
	@Override protected Timestamp cashDate() { return getDateAcct(); }

	@Override
	public boolean reActivateIt() {
		if (usedQty(0).signum() > 0) {
			setProcessMsg("Đã có lệnh khớp theo phiếu này: không mở lại được. Muốn dừng thì Đóng phiếu, muốn đổi thì lập phiếu mới");
			return false;
		}
		return super.reActivateIt();
	}

	@Override
	public int customizeValidActions(String docStatus, Object processing, String orderType, String isSOTrx, int AD_Table_ID, String[] docAction, String[] options, int index) {
		index = super.customizeValidActions(docStatus, processing, orderType, isSOTrx, AD_Table_ID, docAction, options, index);
		if (STATUS_Completed.equals(docStatus)) options[index++] = ACTION_Close;
		return index;
	}
}
