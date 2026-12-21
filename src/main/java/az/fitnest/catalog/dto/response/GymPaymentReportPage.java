package az.fitnest.catalog.dto.response;

import java.util.List;

/** One page of the gym payments report; the totals cover every matching row, not only this page. */
public record GymPaymentReportPage(
    List<GymPaymentReportItem> content,
    int page,
    int size,
    long totalElements,
    int totalPages,
    long totalQrCount,
    double totalAmount
) {}
