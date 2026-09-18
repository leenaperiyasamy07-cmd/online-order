package com.modernricemill.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class PaymentVerifyRequest {

    @NotBlank(message = "Razorpay order id is required")
    @JsonAlias({"razorpay_order_id", "order_id"})
    private String razorpayOrderId;

    @NotBlank(message = "Razorpay payment id is required")
    @JsonAlias({"razorpay_payment_id", "payment_id"})
    private String razorpayPaymentId;

    @NotBlank(message = "Razorpay signature is required")
    @JsonAlias({"razorpay_signature", "signature"})
    private String razorpaySignature;

    @NotNull(message = "Checkout details are required")
    @Valid
    private CheckoutRequest checkout;

    public String getRazorpayOrderId() {
        return razorpayOrderId;
    }

    public void setRazorpayOrderId(String razorpayOrderId) {
        this.razorpayOrderId = razorpayOrderId;
    }

    public String getRazorpayPaymentId() {
        return razorpayPaymentId;
    }

    public void setRazorpayPaymentId(String razorpayPaymentId) {
        this.razorpayPaymentId = razorpayPaymentId;
    }

    public String getRazorpaySignature() {
        return razorpaySignature;
    }

    public void setRazorpaySignature(String razorpaySignature) {
        this.razorpaySignature = razorpaySignature;
    }

    public CheckoutRequest getCheckout() {
        return checkout;
    }

    public void setCheckout(CheckoutRequest checkout) {
        this.checkout = checkout;
    }
}
