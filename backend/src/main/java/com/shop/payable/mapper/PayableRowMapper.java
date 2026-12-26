package com.shop.payable.mapper;

import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/** 한 행 저장·잠금 (4차 원가·대금). lock은 번호 순으로 잠근다 */
@Mapper
public interface PayableRowMapper {

    int insertVendorReturn(com.shop.payable.domain.VendorReturnRow row);

    int updateVendorReturn(com.shop.payable.domain.VendorReturnRow row);

    List<com.shop.payable.domain.VendorReturnRow> lockVendorReturns(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertDisposalWork(com.shop.payable.domain.DisposalWorkRow row);

    int updateDisposalWork(com.shop.payable.domain.DisposalWorkRow row);

    List<com.shop.payable.domain.DisposalWorkRow> lockDisposalWorks(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertDisposalWorkLine(com.shop.payable.domain.DisposalWorkLineRow row);

    int updateDisposalWorkLine(com.shop.payable.domain.DisposalWorkLineRow row);

    List<com.shop.payable.domain.DisposalWorkLineRow> lockDisposalWorkLines(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertSupplierPayment(com.shop.payable.domain.SupplierPaymentRow row);

    int updateSupplierPayment(com.shop.payable.domain.SupplierPaymentRow row);

    com.shop.payable.domain.SupplierPaymentRow findSupplierPayment(@org.apache.ibatis.annotations.Param("id") long id);

    List<com.shop.payable.domain.SupplierPaymentRow> lockSupplierPayments(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);

    int insertPurchaseLedger(com.shop.payable.domain.PurchaseLedgerRow row);

    int updatePurchaseLedger(com.shop.payable.domain.PurchaseLedgerRow row);

    List<com.shop.payable.domain.PurchaseLedgerRow> lockPurchaseLedgers(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);
}
