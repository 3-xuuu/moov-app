package com.moovpark.moovapp.invoice;

/**
 * Thông tin người mua gửi lên để ghi trên hoá đơn. Dữ liệu cá nhân (mã số thuế của cá nhân ở Việt Nam là số định danh), nên {@code toString} bị che:
 * record này nằm trong thân yêu cầu tạo đơn.
 *
 * @param buyerType COMPANY hay PERSONAL
 * @param country   nước của người mua (ISO alpha-2), quyết định luật mã số thuế
 * @param locale    ngôn ngữ thư gửi người mua; trống thì theo đơn hàng
 * @param taxCode   bắt buộc với COMPANY, như {@code address}
 */
public record InvoiceDetails(String buyerType, String country, String locale, String name, String taxCode, String address, String email, String note) {

    @Override
    public String toString() {
        return "InvoiceDetails[***]";
    }
}
