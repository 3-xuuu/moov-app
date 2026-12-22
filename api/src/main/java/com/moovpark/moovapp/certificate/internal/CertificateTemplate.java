package com.moovpark.moovapp.certificate.internal;

/**
 * Phần trung tâm tuỳ chỉnh được của chứng chỉ; bố cục cố định, và QR, mã, tên, khoá, ngày luôn hiện. Chuỗi null là dùng chữ hay màu mặc định. Bản này cũng là thứ được chụp vào
 * {@code certificates.template} lúc cấp, nên chỉ thêm trường, không đổi nghĩa trường cũ.
 *
 * @param logoKey key logo trong bucket công khai, chỉ có ở bản chụp (logo đổi sau đó không đổi chứng chỉ đã phát)
 */
record CertificateTemplate(String titleEn, String titleVi, String statementEn, String statementVi, String primaryColor, String accentColor, boolean showLogo, boolean showScore,
                           String signerName, String signerTitle, String signatureKey, String stampKey, String logoKey) {

    /** Mẫu của trung tâm chưa tuỳ chỉnh, và của chứng chỉ cấp trước khi có mẫu. */
    static final CertificateTemplate DEFAULT = new CertificateTemplate(null, null, null, null, null, null, false, true, null, null, null, null, null);

    CertificateTemplate withLogo(String key) {
        return new CertificateTemplate(titleEn, titleVi, statementEn, statementVi, primaryColor, accentColor, showLogo, showScore, signerName, signerTitle, signatureKey, stampKey, key);
    }
}
