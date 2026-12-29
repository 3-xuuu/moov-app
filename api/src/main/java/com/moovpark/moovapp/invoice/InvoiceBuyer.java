package com.moovpark.moovapp.invoice;

/** Phần được mã hoá của một yêu cầu ({@code invoice_requests.details_enc}). Chỉ người bán đọc được; {@code toString} bị che. */
public record InvoiceBuyer(String name, String taxCode, String address, String email, String note) {

    @Override
    public String toString() {
        return "InvoiceBuyer[***]";
    }
}
