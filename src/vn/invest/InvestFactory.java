package vn.invest;

import java.sql.ResultSet;

import org.adempiere.base.IDocFactory;
import org.adempiere.base.IModelFactory;
import org.compiere.model.MAcctSchema;
import org.compiere.model.MTable;
import org.compiere.model.PO;
import org.compiere.util.Env;
import org.idempiere.acct.IDoc;

import vn.invest.acct.Doc_Invest;
import vn.invest.model.*;

/** Đăng ký model và lớp ghi sổ. Thuộc tính gaap="*" là bắt buộc để máy kế toán tìm thấy. */
public class InvestFactory implements IModelFactory, IDocFactory {

	@Override
	public Class<?> getClass(String t) {
		switch (t) {
		case MInvSecurity.Table_Name: return MInvSecurity.class;
		case MInvPortfolio.Table_Name: return MInvPortfolio.class;
		case MInvTrade.Table_Name: return MInvTrade.class;
		case MInvEvent.Table_Name: return MInvEvent.class;
		case MInvPeriodEnd.Table_Name: return MInvPeriodEnd.class;
		case MInvProposal.Table_Name: return MInvProposal.class;
		default: return null;
		}
	}

	@Override
	public PO getPO(String t, int id, String trx) {
		switch (t) {
		case MInvSecurity.Table_Name: return new MInvSecurity(Env.getCtx(), id, trx);
		case MInvPortfolio.Table_Name: return new MInvPortfolio(Env.getCtx(), id, trx);
		case MInvTrade.Table_Name: return new MInvTrade(Env.getCtx(), id, trx);
		case MInvEvent.Table_Name: return new MInvEvent(Env.getCtx(), id, trx);
		case MInvPeriodEnd.Table_Name: return new MInvPeriodEnd(Env.getCtx(), id, trx);
		case MInvProposal.Table_Name: return new MInvProposal(Env.getCtx(), id, trx);
		default: return null;
		}
	}

	@Override
	public PO getPO(String t, ResultSet rs, String trx) {
		switch (t) {
		case MInvSecurity.Table_Name: return new MInvSecurity(Env.getCtx(), rs, trx);
		case MInvPortfolio.Table_Name: return new MInvPortfolio(Env.getCtx(), rs, trx);
		case MInvTrade.Table_Name: return new MInvTrade(Env.getCtx(), rs, trx);
		case MInvEvent.Table_Name: return new MInvEvent(Env.getCtx(), rs, trx);
		case MInvPeriodEnd.Table_Name: return new MInvPeriodEnd(Env.getCtx(), rs, trx);
		case MInvProposal.Table_Name: return new MInvProposal(Env.getCtx(), rs, trx);
		default: return null;
		}
	}

	@Override
	public IDoc getDocument(MAcctSchema as, int AD_Table_ID, ResultSet rs, String trx) {
		switch (MTable.getTableName(Env.getCtx(), AD_Table_ID)) {
		case MInvTrade.Table_Name: return new Doc_Invest(as, MInvTrade.class, rs, MInvTrade.DOCBASETYPE, trx);
		case MInvEvent.Table_Name: return new Doc_Invest(as, MInvEvent.class, rs, MInvEvent.DOCBASETYPE, trx);
		case MInvPeriodEnd.Table_Name: return new Doc_Invest(as, MInvPeriodEnd.class, rs, MInvPeriodEnd.DOCBASETYPE, trx);
		default: return null;
		}
	}
}
