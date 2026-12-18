package vn.invest.model;

import java.sql.ResultSet;
import java.util.Properties;

/** Danh mục đầu tư: phân loại, công ty chứng khoán, hạn mức và tài khoản kế toán. */
public class MInvPortfolio extends InvPO {
	private static final long serialVersionUID = 1L;
	public static final String Table_Name = "INV_Portfolio";
	public static final String CLASS_Trading = "T", CLASS_HeldToMaturity = "H";

	public MInvPortfolio(Properties ctx, int id, String trx) { super(ctx, id, trx); }
	public MInvPortfolio(Properties ctx, ResultSet rs, String trx) { super(ctx, rs, trx); }
	@Override protected String tableName() { return Table_Name; }

	public boolean isTrading() { return CLASS_Trading.equals(str("PortfolioClass")); }
	/** Lệnh mua, bán phải theo một phiếu đề xuất đã duyệt */
	public boolean isRequireProposal() { return get_ValueAsBoolean("IsRequireProposal"); }
	/** Chặn lệnh mua khi tài khoản tại công ty chứng khoán không đủ tiền. Tắt với tài khoản ký quỹ (margin) */
	public boolean isCheckCash() { return get_ValueAsBoolean("IsCheckCash"); }

	@Override
	protected boolean beforeSave(boolean newRecord) {
		if (!newRecord && (is_ValueChanged("PortfolioClass") || is_ValueChanged("AD_Org_ID"))
				&& org.compiere.util.DB.getSQLValueEx(get_TrxName(), "SELECT COUNT(*) FROM INV_Movement WHERE INV_Portfolio_ID=?", get_ID()) > 0) {
			// TT99: không chuyển qua lại giữa chứng khoán kinh doanh và nắm giữ đến đáo hạn
			log.saveError("Error", "Danh mục đã có giao dịch, không được đổi phân loại hoặc đơn vị");
			return false;
		}
		return true;
	}
}
