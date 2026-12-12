package com.boris.demo.paymentservice.mappers;

import com.boris.demo.paymentservice.entity.PaymentEntity;
import com.boris.demo.paymentservice.model.Payment;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper( componentModel = "spring")
public interface PaymentMapper {

    @Mapping( target = "statusReason", source = "statusReason.text")
    Payment paymentEntityToPayment(PaymentEntity paymentEntity );
}
