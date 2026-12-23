package com.store.payment.service;

import com.store.common.exception.BusinessException;
import com.store.common.exception.ConflictException;
import com.store.common.exception.ForbiddenException;
import com.store.common.exception.OrderExpiredException;
import com.store.common.exception.ResourceNotFoundException;
import com.store.order.entity.Order;
import com.store.order.entity.OrderStatus;
import com.store.order.repository.OrderRepository;
import com.store.order.service.OrderService;
import com.store.payment.dto.PaymentRequest;
import com.store.payment.dto.PaymentResponse;
import com.store.payment.entity.Payment;
import com.store.payment.entity.PaymentCollectionStatus;
import com.store.payment.entity.PaymentMethod;
import com.store.payment.entity.PaymentStatus;
import com.store.payment.repository.PaymentRepository;
import com.store.user.entity.User;
import com.store.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final OrderService orderService;

    /**
     * ALI STORE does not accept online payments. Checkout records only the
     * cash-on-delivery collection method; this endpoint remains for compatible
     * clients and is deliberately fail-closed for cards and PayPal.
     */
    @Transactional(noRollbackFor = OrderExpiredException.class)
    public PaymentResponse processPayment(String email, PaymentRequest request) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Order order = orderRepository.findByIdForUpdate(request.getOrderId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Order not found with id: " + request.getOrderId()));

        if (!order.getUser().getId().equals(user.getId())) {
            throw new ForbiddenException("This order does not belong to you");
        }

        if (request.getMethod() != PaymentMethod.CASH_ON_DELIVERY) {
            throw new ConflictException(
                    "Electronic payments are disabled. Place the order through WhatsApp and pay on delivery.");
        }

        if (orderService.expireIfReservationElapsed(order)) {
            throw new OrderExpiredException("Order reservation has expired");
        }

        if (order.getStatus() != OrderStatus.PENDING) {
            throw new ConflictException("Cash on delivery can only be recorded for a pending order");
        }

        if (order.getTotalAmount().compareTo(request.getAmount()) != 0) {
            throw new BusinessException("Payment amount does not match the order total");
        }

        Payment existing = paymentRepository.findByOrderId(request.getOrderId()).orElse(null);
        if (existing != null) {
            if (existing.getMethod() == PaymentMethod.CASH_ON_DELIVERY
                    && existing.getAmount().compareTo(request.getAmount()) == 0) {
                return mapToResponse(existing);
            }
            throw new ConflictException("A payment record already exists for this order");
        }

        Payment codPayment = paymentRepository.save(Payment.builder()
                .orderId(request.getOrderId())
                .amount(request.getAmount())
                .method(PaymentMethod.CASH_ON_DELIVERY)
                .status(PaymentStatus.PENDING)
                .idempotencyKey("order-" + request.getOrderId())
                .collectionStatus(PaymentCollectionStatus.PENDING)
                .build());

        // Do not move the order to PROCESSING here. The administrator must first
        // confirm the WhatsApp conversation, then explicitly start fulfillment.
        return mapToResponse(codPayment);
    }

    @Transactional
    public PaymentResponse confirmCodCollectionByPaymentId(Long paymentId) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));

        if (payment.getMethod() != PaymentMethod.CASH_ON_DELIVERY) {
            throw new ConflictException("This payment is not cash on delivery");
        }

        return confirmCodCollection(payment.getOrderId());
    }

    @Transactional
    public PaymentResponse confirmCodCollection(Long orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

        if (order.getStatus() != OrderStatus.DELIVERED) {
            throw new ConflictException("COD can only be collected after the order is delivered");
        }

        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found for order id: " + orderId));

        if (payment.getMethod() != PaymentMethod.CASH_ON_DELIVERY) {
            throw new ConflictException("This order does not use cash on delivery");
        }

        if (payment.getCollectionStatus() == PaymentCollectionStatus.COLLECTED) {
            return mapToResponse(payment);
        }

        if (payment.getCollectionStatus() != PaymentCollectionStatus.PENDING) {
            throw new ConflictException("COD payment is not awaiting collection");
        }

        payment.setCollectionStatus(PaymentCollectionStatus.COLLECTED);
        payment.setStatus(PaymentStatus.COMPLETED);
        return mapToResponse(paymentRepository.save(payment));
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPaymentByOrderId(String email, Long orderId) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Order not found with id: " + orderId));
        if (!order.getUser().getId().equals(user.getId())) {
            throw new ForbiddenException("This order does not belong to you");
        }
        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Payment not found for order id: " + orderId));
        return mapToResponse(payment);
    }

    private PaymentResponse mapToResponse(Payment payment) {
        return PaymentResponse.builder()
                .id(payment.getId())
                .orderId(payment.getOrderId())
                .amount(payment.getAmount())
                .method(payment.getMethod())
                .status(payment.getStatus())
                .transactionId(payment.getTransactionId())
                .collectionStatus(payment.getCollectionStatus())
                .createdAt(payment.getCreatedAt())
                .build();
    }
}
