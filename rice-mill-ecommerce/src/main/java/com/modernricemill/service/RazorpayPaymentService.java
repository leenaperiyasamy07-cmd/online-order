package com.modernricemill.service;

import com.modernricemill.dto.CheckoutRequest;
import com.modernricemill.entity.Order;
import com.modernricemill.entity.PaymentMethod;
import com.modernricemill.entity.Product;
import com.modernricemill.entity.Role;
import com.modernricemill.entity.User;
import com.modernricemill.repository.ProductRepository;
import com.modernricemill.security.CustomUserDetails;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import jakarta.servlet.http.HttpSession;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class RazorpayPaymentService {

    private static final int MIN_AMOUNT_PAISE = 100;

    private final CartService cartService;
    private final ProductRepository productRepository;
    private final OrderService orderService;
    private final String keyId;
    private final String keySecret;

    public RazorpayPaymentService(
            CartService cartService,
            ProductRepository productRepository,
            OrderService orderService,
            @Value("${razorpay.key-id:}") String keyId,
            @Value("${razorpay.key-secret:}") String keySecret) {
        this.cartService = cartService;
        this.productRepository = productRepository;
        this.orderService = orderService;
        this.keyId = keyId == null ? "" : keyId.trim();
        this.keySecret = keySecret == null ? "" : keySecret.trim();
    }

    public boolean isConfigured() {
        return !keyId.isBlank() && !keySecret.isBlank();
    }

    public String getKeyId() {
        return keyId;
    }

    public Map<String, Object> createRazorpayOrder(Authentication auth, HttpSession session) {
        requireCustomer(auth);
        requireConfigured();

        BigDecimal total = cartTotal(session);
        if (total.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cart is empty");
        }

        int amountPaise = total.multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .intValueExact();

        if (amountPaise < MIN_AMOUNT_PAISE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Minimum payment amount is 100 paise (₹1)");
        }

        try {
            RazorpayClient client = new RazorpayClient(keyId, keySecret);
            JSONObject options = new JSONObject();
            options.put("amount", amountPaise);
            options.put("currency", "INR");
            options.put("receipt", "rcpt_" + System.currentTimeMillis());
            options.put("payment_capture", 1);

            com.razorpay.Order rzOrder = client.orders.create(options);
            String orderId = rzOrder.get("id");

            Map<String, Object> res = new LinkedHashMap<>();
            // Standard Checkout contract
            res.put("order_id", orderId);
            res.put("amount", amountPaise);
            res.put("currency", "INR");
            // KEY_ID only (never KEY_SECRET) for frontend Checkout.js
            res.put("key_id", keyId);
            // Compat aliases used by existing checkout UI
            res.put("keyId", keyId);
            res.put("razorpayOrderId", orderId);
            res.put("displayAmount", total);
            return res;
        } catch (RazorpayException e) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not create Razorpay order: " + e.getMessage());
        }
    }

    /**
     * HMAC-SHA256(order_id + "|" + payment_id, KEY_SECRET) compared to razorpay_signature.
     */
    public boolean verifySignature(String orderId, String paymentId, String signature) {
        if (orderId == null || orderId.isBlank()
                || paymentId == null || paymentId.isBlank()
                || signature == null || signature.isBlank()) {
            return false;
        }
        String expected = hmacSha256(orderId + "|" + paymentId, keySecret);
        return constantTimeEquals(expected, signature);
    }

    @Transactional
    public Order verifyAndConfirm(
            Authentication auth,
            HttpSession session,
            String razorpayOrderId,
            String razorpayPaymentId,
            String razorpaySignature,
            CheckoutRequest checkout) {
        requireCustomer(auth);
        requireConfigured();

        if (razorpayOrderId == null || razorpayOrderId.isBlank()
                || razorpayPaymentId == null || razorpayPaymentId.isBlank()
                || razorpaySignature == null || razorpaySignature.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing payment verification fields");
        }

        if (checkout == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Checkout details are required");
        }

        if (!verifySignature(razorpayOrderId, razorpayPaymentId, razorpaySignature)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment signature verification failed");
        }

        checkout.setPaymentMethod(PaymentMethod.ONLINE);
        return orderService.checkoutAfterOnlinePayment(
                auth, session, checkout, razorpayOrderId, razorpayPaymentId);
    }

    private String hmacSha256(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to verify payment signature");
        }
    }

    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        byte[] left = a.getBytes(StandardCharsets.UTF_8);
        byte[] right = b.getBytes(StandardCharsets.UTF_8);
        if (left.length != right.length) {
            return false;
        }
        int result = 0;
        for (int i = 0; i < left.length; i++) {
            result |= left[i] ^ right[i];
        }
        return result == 0;
    }

    private BigDecimal cartTotal(HttpSession session) {
        Map<Long, Integer> cart = cartService.getCart(session);
        if (cart.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<Long, Integer> e : cart.entrySet()) {
            Product product = productRepository.findById(e.getKey())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid product in cart"));
            total = total.add(product.getPrice().multiply(BigDecimal.valueOf(e.getValue())));
        }
        return total;
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Online payment is not configured. Set RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET in .env");
        }
    }

    private User requireCustomer(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof CustomUserDetails principal)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in with your phone to place an order");
        }
        if (principal.getUser().getRole() != Role.ROLE_USER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only customers can place orders");
        }
        return principal.getUser();
    }
}
