import { expect, test } from '@playwright/test';
import { lookupCustomHost } from '../src/shared/customHost';

// Host không phải tên miền (địa chỉ IP, một nhãn, ký tự lạ) bị loại ngay, không gọi api (host lạ bịa ra hàng loạt không dồn được api).
test('host không có dạng tên miền không bao giờ là tên miền riêng', async () => {
  for (const host of ['127.0.0.1', '10.0.0.1', '192.168.1.20', 'localhost', 'a_b.example', 'x.123', '', 'a'.repeat(260) + '.com']) {
    expect(await lookupCustomHost(host), host).toEqual({ status: 'ok', slug: null });
  }
});
