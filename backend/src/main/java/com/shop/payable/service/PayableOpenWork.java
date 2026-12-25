package com.shop.payable.service;

import com.shop.payable.mapper.PayableMapper;
import com.shop.payable.mapper.VendorReturnMapper;
import com.shop.sourcing.service.SupplierOpenWork;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** 협력사와 거래를 끝내지 못하게 막는 남은 돈 (WC-437 A). 합계가 0원이어도 지급에 담지 않은 대금이 있으면 남은 일이다 */
@Component
public class PayableOpenWork implements SupplierOpenWork {

    private final PayableMapper mapper;
    private final VendorReturnMapper returns;

    public PayableOpenWork(PayableMapper mapper, VendorReturnMapper returns) {
        this.mapper = mapper;
        this.returns = returns;
    }

    @Override
    public List<Item> find(long supplierVendorId) {
        List<Item> out = new ArrayList<>();
        long unpaid = mapper.countUnpaidLedgers(supplierVendorId);
        if (unpaid > 0) out.add(new Item("UNPAID_LEDGER", unpaid + "건"));
        for (String no : mapper.findOpenPaymentNos(supplierVendorId)) out.add(new Item("SUPPLIER_PAYMENT", no));
        for (String no : returns.findOpenNos(supplierVendorId)) out.add(new Item("VENDOR_RETURN", no));
        return out;
    }
}
