package com.modernricemill.api;

import com.modernricemill.dto.CheckoutRequest;
import com.modernricemill.dto.PaymentVerifyRequest;
import com.modernricemill.entity.Order;
import com.modernricemill.entity.PaymentMethod;
import com.modernricemill.service.RazorpayPaymentService;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Razorpay Standard Checkout endpoints.
 * Primary paths: POST /api/create-order, POST /api/verify-payment
 * Compat aliases under /api/payments/** kept for existing clients.
 */
@RestController
public class PaymentApiController {

    private final RazorpayPaymentService razorpayPaymentService;

    public PaymentApiController(RazorpayPaymentService razorpayPaymentService) {
        this.razorpayPaymentService = razorpayPaymentService;
    }

    @PostMapping({"/api/create-order", "/api/payments/create-order"})
    public ResponseEntity<Map<String, Object>> createOrder(Authentication authentication, HttpSession session) {
        return ResponseEntity.ok(razorpayPaymentService.createRazorpayOrder(authentication, session));
    }

    @PostMapping({"/api/verify-payment", "/api/payments/verify"})
    public ResponseEntity<Map<String, Object>> verifyPayment(
            Authentication authentication,
            HttpSession session,
            @Valid @RequestBody PaymentVerifyRequest body) {
        CheckoutRequest checkout = body.getCheckout();
        if (checkout != null) {
            checkout.setPaymentMethod(PaymentMethod.ONLINE);
        }

        Order o = razorpayPaymentService.verifyAndConfirm(
                authentication,
                session,
                body.getRazorpayOrderId(),
                body.getRazorpayPaymentId(),
                body.getRazorpaySignature(),
                checkout);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("message", "Payment verified and order confirmed");
        res.put("orderId", o.getId());
        res.put("status", o.getStatus().name());
        res.put("total", o.getTotalPrice());
        res.put("paymentMethod", o.getPaymentMethod().name());
        if (o.getEstimatedDeliveryAt() != null) {
            res.put("estimatedDeliveryAt", o.getEstimatedDeliveryAt().toString());
        }
        return ResponseEntity.ok(res);
    }
}
