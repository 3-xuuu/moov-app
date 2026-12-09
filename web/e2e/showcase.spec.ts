import { expect, test, type Page } from '@playwright/test';
import { resetRateLimits, setSetting, settingValue } from './devDb';
import { secondStudent } from './arenaFlow';
import { adminUrl } from './helpers';
import { jrProject } from './jr';
import { stageProject } from './sb3';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Dự án Xưởng App đã lưu của em: một nút, bấm đổi chữ của nhãn. */
const APP_DESIGN = {
  components: [
    { id: 'Button1', type: 'Button', parent: null, props: { Text: 'Bấm vào đây' } },
    { id: 'Label1', type: 'Label', parent: null, props: { Text: 'Chưa bấm', FontSize: 24 } },
  ],
};
const APP_BLOCKS = [{ type: 'event', component: 'Button1', event: 'Click', body: [{ type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'text', value: 'Đã bấm!' } }] }];

/** Em lưu dự án của hai bài (Xưởng App và Sân khấu Khối) qua api như trình duyệt làm. */
async function seedProjects(owner: Page, student: Page, home: string, courseId: string) {
  const adminOrigin = new URL(owner.url()).origin;
  const tree = await (await owner.request.get(`${adminOrigin}/api/admin/courses/${courseId}`)).json();
  const activities = tree.modules[0].lessons[0].activities as { id: string; type: string }[];
  const app = activities.find((activity) => activity.type === 'APP_BUILDER')!.id;
  const stage = activities.find((activity) => activity.type === 'BLOCK_STAGE')!.id;
  const putApp = await student.request.put(`${home}/api/student/courses/${courseId}/activities/${app}/project`, {
    headers: { Origin: home },
    data: { version: 0, design: APP_DESIGN, blocks: APP_BLOCKS },
  });
  expect(putApp.ok(), await putApp.text()).toBeTruthy();
  const putStage = await student.request.put(`${home}/api/student/courses/${courseId}/activities/${stage}/stage/project`, {
    headers: { Origin: home, 'Content-Type': 'application/octet-stream', 'X-Project-Version': '0' },
    data: stageProject(),
  });
  expect(putStage.ok(), await putStage.text()).toBeTruthy();
}

async function share(student: Page, home: string, projectName: string, title: string) {
  await student.goto(`${home}/showcase`);
  await student.getByRole('button', { name: 'Chia sẻ dự án' }).click();
  const dialog = student.getByRole('dialog', { name: 'Chia sẻ dự án của em' });
  await dialog.getByRole('radio', { name: new RegExp(projectName) }).check();
  // Chưa gõ tay thì tên theo bài đang chọn; chữ ở ô nhập đếm theo ký tự (emoji là một).
  await expect(dialog.getByLabel('Tên tác phẩm')).toHaveValue(projectName);
  await dialog.getByLabel('Tên tác phẩm').fill(title);
  await dialog.getByRole('button', { name: 'Gửi lên phòng trưng bày' }).click();
  await expect(student.getByText('Đã gửi! Giáo viên sẽ duyệt')).toBeVisible();
}

const noOverflow = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth);

test('phòng trưng bày: em gửi, giáo viên duyệt, bạn cùng trung tâm thấy, thả cảm xúc, báo cáo, và nút dừng khẩn (G2)', async ({ page, browser }, testInfo) => {
  test.setTimeout(300_000);
  const enabled = settingValue('showcase.enabled');
  setSetting('showcase.enabled', 'true');
  try {
    const { center, student, home, courseId } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true, null, 0, false, true);
    await seedProjects(page, student, home, courseId);

    // Em A gửi hai dự án: chờ duyệt, chỉ chính em thấy ở "Của em"; chưa ai khác thấy.
    await share(student, home, 'App đếm', 'Game bấm nút');
    await student.getByRole('tab', { name: 'Của em' }).click();
    const mine = student.getByRole('article').filter({ hasText: 'Game bấm nút' });
    await expect(mine.getByText('Chờ giáo viên duyệt', { exact: true })).toBeVisible();
    await student.getByRole('button', { name: 'Chia sẻ dự án' }).click();
    const dialog = student.getByRole('dialog', { name: 'Chia sẻ dự án của em' });
    await dialog.getByRole('radio', { name: /Cho mèo đi/ }).check();
    await expect(dialog.getByLabel('Tên tác phẩm')).toHaveValue('Cho mèo đi');
    await dialog.getByRole('radio', { name: /App đếm/ }).check();
    await expect(dialog.getByLabel('Tên tác phẩm')).toHaveValue('App đếm');
    await dialog.getByRole('radio', { name: /Cho mèo đi/ }).check();
    await dialog.getByLabel('Tên tác phẩm').fill('😀'.repeat(45));
    await expect(dialog.getByLabel('Tên tác phẩm')).toHaveValue('😀'.repeat(40));
    await dialog.getByRole('radio', { name: /App đếm/ }).check();
    // Đã gõ tay: đổi bài không ghi đè.
    await expect(dialog.getByLabel('Tên tác phẩm')).toHaveValue('😀'.repeat(40));
    await dialog.getByRole('radio', { name: /Cho mèo đi/ }).check();
    await dialog.getByLabel('Tên tác phẩm').fill('Mèo đi dạo');
    await dialog.getByRole('button', { name: 'Gửi lên phòng trưng bày' }).click();
    await expect(student.getByRole('article').filter({ hasText: 'Mèo đi dạo' })).toBeVisible();
    await student.screenshot({ path: `${testInfo.outputPath('mine')}.png` });
    expect(await noOverflow(student)).toBe(true);

    const friend = await secondStudent(page, browser, center.slug, home);
    await friend.goto(`${home}/showcase`);
    await expect(friend.getByText('Chưa có tác phẩm nào. Em hãy là người đầu tiên chia sẻ nhé!')).toBeVisible();

    // Giáo viên: hàng chờ có hai mục, xem trước tác phẩm APP chạy được, duyệt cả hai.
    await page.goto(adminUrl(center.slug, '/showcase'));
    await expect(page.getByRole('heading', { name: 'Phòng trưng bày', level: 1 })).toBeVisible();
    const appRow = page.getByRole('article').filter({ hasText: 'Game bấm nút' });
    await expect(appRow.getByText('Chờ duyệt', { exact: true })).toBeVisible();
    await expect(page.getByRole('article').filter({ hasText: 'Mèo đi dạo' })).toBeVisible();
    await appRow.getByRole('button', { name: /Xem trước/ }).click();
    const preview = page.getByRole('dialog', { name: /Xem trước: Game bấm nút/ });
    await preview.getByRole('group', { name: /Màn hình Screen1/ }).getByRole('button', { name: 'Bấm vào đây' }).click();
    await expect(preview.getByText('Đã bấm!')).toBeVisible();
    await page.screenshot({ path: `${testInfo.outputPath('admin-preview')}.png` });
    await preview.getByRole('button', { name: 'Đóng' }).click();
    await appRow.getByRole('button', { name: /^Duyệt/ }).click();
    await expect(page.getByRole('article').filter({ hasText: 'Game bấm nút' })).toBeHidden();
    await page.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByRole('button', { name: /^Duyệt/ }).click();
    await expect(page.getByText('Không có tác phẩm nào chờ duyệt.')).toBeVisible();
    await page.getByRole('tab', { name: 'Đã duyệt' }).click();
    await expect(page.getByRole('article')).toHaveCount(2);

    // Bạn cùng trung tâm thấy hai tác phẩm (biệt danh, không tên thật), lọc theo loại, thả cảm xúc và đổi/bỏ cảm xúc.
    await friend.goto(`${home}/showcase`);
    const card = friend.getByRole('article').filter({ hasText: 'Game bấm nút' });
    await expect(card).toBeVisible();
    await expect(friend.getByRole('article')).toHaveCount(2);
    await friend.getByRole('button', { name: 'Xưởng App', exact: true }).click();
    await expect(friend.getByRole('article')).toHaveCount(1);
    await friend.getByRole('button', { name: 'Tất cả', exact: true }).click();
    await expect(friend.getByRole('article')).toHaveCount(2);
    await card.getByRole('button', { name: 'Yêu thích' }).click();
    await expect(card.getByRole('button', { name: 'Yêu thích' })).toHaveAttribute('aria-pressed', 'true');
    await expect(card.getByText('1 cảm xúc')).toBeVisible();
    await card.getByRole('button', { name: 'Vỗ tay' }).click();
    await expect(card.getByRole('button', { name: 'Vỗ tay' })).toHaveAttribute('aria-pressed', 'true');
    await expect(card.getByRole('button', { name: 'Yêu thích' })).toHaveAttribute('aria-pressed', 'false');
    await expect(card.getByText('1 cảm xúc')).toBeVisible();
    await friend.screenshot({ path: `${testInfo.outputPath('gallery')}.png` });
    expect(await noOverflow(friend)).toBe(true);

    // Chơi tác phẩm APP: chạy được. Tác phẩm của bạn không có nút xoá, của mình thì không có cảm xúc.
    await card.getByRole('link', { name: /Xem và chơi/ }).click();
    await expect(friend.getByRole('heading', { name: 'Game bấm nút', level: 1 })).toBeVisible();
    await friend.getByRole('group', { name: /Màn hình Screen1/ }).getByRole('button', { name: 'Bấm vào đây' }).click();
    await expect(friend.getByText('Đã bấm!')).toBeVisible();
    await expect(friend.getByRole('button', { name: 'Xoá', exact: true })).toHaveCount(0);

    // Chơi tác phẩm Sân khấu Khối: trình chạy chỉ xem, có nút cờ xanh.
    await friend.goto(`${home}/showcase`);
    await friend.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByRole('link', { name: /Xem và chơi/ }).click();
    await expect(friend.frameLocator('iframe[title="Sân khấu khối của tác phẩm"]').locator('body')).toBeAttached({ timeout: 30_000 });
    await expect(friend.getByRole('button', { name: 'Cờ xanh: chạy thử' })).toBeVisible({ timeout: 90_000 });
    await friend.screenshot({ path: `${testInfo.outputPath('stage-play')}.png` });

    // Em A thấy số cảm xúc nhưng không có nút thả cảm xúc hay báo cáo cho tác phẩm của mình.
    await student.goto(`${home}/showcase`);
    const own = student.getByRole('article').filter({ hasText: 'Game bấm nút' });
    await expect(own.getByText('1 cảm xúc')).toBeVisible();
    await expect(own.getByRole('button', { name: 'Yêu thích' })).toHaveCount(0);
    await expect(own.getByRole('button', { name: 'Báo cáo' })).toHaveCount(0);

    // Báo cáo: phải chọn lý do rồi xác nhận; báo xong nút đổi thành "Đã báo cáo", giáo viên thấy số báo cáo.
    await friend.goto(`${home}/showcase`);
    const stageCard = friend.getByRole('article').filter({ hasText: 'Mèo đi dạo' });
    await stageCard.getByRole('button', { name: 'Báo cáo' }).click();
    const report = friend.getByRole('dialog', { name: 'Báo cáo tác phẩm này?' });
    await expect(report.getByRole('button', { name: 'Gửi báo cáo' })).toBeDisabled();
    await report.getByRole('radio', { name: 'Chép của người khác' }).check();
    await report.getByRole('button', { name: 'Gửi báo cáo' }).click();
    await expect(stageCard.getByRole('button', { name: 'Đã báo cáo' })).toBeDisabled();
    await page.goto(adminUrl(center.slug, '/showcase'));
    await page.getByRole('tab', { name: 'Đã duyệt' }).click();
    await expect(page.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByText('1 báo cáo')).toBeVisible();

    // Giáo viên ẩn tác phẩm APP: bạn không thấy nữa, em A thấy "Đang bị ẩn".
    await page.getByRole('article').filter({ hasText: 'Game bấm nút' }).getByRole('button', { name: /^Ẩn/ }).click();
    await page.getByRole('tab', { name: 'Đã ẩn' }).click();
    const hidden = page.getByRole('article').filter({ hasText: 'Game bấm nút' });
    await expect(hidden.getByText('Giáo viên ẩn')).toBeVisible();
    await friend.goto(`${home}/showcase`);
    await expect(friend.getByRole('article')).toHaveCount(1);
    await student.goto(`${home}/showcase`);
    await student.getByRole('tab', { name: 'Của em' }).click();
    await expect(student.getByRole('article').filter({ hasText: 'Game bấm nút' }).getByText('Đang bị ẩn', { exact: true })).toBeVisible();

    // Giáo viên xoá hẳn tác phẩm đã ẩn (có hỏi lại).
    await hidden.getByRole('button', { name: /^Xoá/ }).click();
    await page.getByRole('dialog', { name: 'Xoá tác phẩm này?' }).getByRole('button', { name: 'Xoá tác phẩm' }).click();
    await expect(page.getByText('Không có tác phẩm nào bị ẩn.')).toBeVisible();

    // Em A tự xoá tác phẩm còn lại của mình (có hỏi lại).
    await student.goto(`${home}/showcase`);
    await student.getByRole('tab', { name: 'Của em' }).click();
    await student.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByRole('button', { name: 'Xoá' }).click();
    await student.getByRole('dialog', { name: 'Xoá tác phẩm này?' }).getByRole('button', { name: 'Xoá tác phẩm' }).click();
    await expect(student.getByText('Em chưa chia sẻ tác phẩm nào.')).toBeVisible();

    // Nút dừng khẩn: tắt thì bạn thấy trạng thái đóng, lối vào ở menu Em biến mất, và mở thẳng một tác phẩm cũng báo đóng.
    await friend.goto(`${home}/me`);
    await expect(friend.getByRole('link', { name: /Phòng trưng bày/ })).toBeVisible();
    setSetting('showcase.enabled', 'false');
    await friend.goto(`${home}/showcase`);
    await expect(friend.getByRole('heading', { name: 'Phòng trưng bày đang đóng' })).toBeVisible();
    await expect(friend.getByRole('article')).toHaveCount(0);
    await friend.screenshot({ path: `${testInfo.outputPath('closed')}.png` });
    await friend.goto(`${home}/me`);
    await expect(friend.getByRole('link', { name: /Sổ tay từ vựng/ })).toBeVisible();
    await expect(friend.getByRole('link', { name: /Phòng trưng bày/ })).toHaveCount(0);
  } finally {
    setSetting('showcase.enabled', enabled);
  }
});

test('remix: em sao tác phẩm đã duyệt của bạn thành dự án tự do, xem, chạy thử, xoá, số remix, trần và nút dừng khẩn (G3)', async ({ page, browser }, testInfo) => {
  test.setTimeout(300_000);
  const enabled = settingValue('showcase.enabled');
  const cap = settingValue('showcase.free_projects_max');
  setSetting('showcase.enabled', 'true');
  try {
    const { center, student, home, courseId } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, true, null, 0, false, true);
    await seedProjects(page, student, home, courseId);
    await share(student, home, 'App đếm', 'Game bấm nút');
    await student.getByRole('button', { name: 'Chia sẻ dự án' }).click();
    const dialog = student.getByRole('dialog', { name: 'Chia sẻ dự án của em' });
    await dialog.getByRole('radio', { name: /Cho mèo đi/ }).check();
    await dialog.getByLabel('Tên tác phẩm').fill('Mèo đi dạo');
    await dialog.getByRole('button', { name: 'Gửi lên phòng trưng bày' }).click();
    await expect(student.getByRole('article').filter({ hasText: 'Mèo đi dạo' })).toBeVisible();

    // Giáo viên duyệt cả hai.
    await page.goto(adminUrl(center.slug, '/showcase'));
    await page.getByRole('article').filter({ hasText: 'Game bấm nút' }).getByRole('button', { name: /^Duyệt/ }).click();
    await expect(page.getByRole('article').filter({ hasText: 'Game bấm nút' })).toBeHidden();
    await page.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByRole('button', { name: /^Duyệt/ }).click();
    await expect(page.getByText('Không có tác phẩm nào chờ duyệt.')).toBeVisible();

    // Tác phẩm của chính em không có nút Remix; bạn chưa remix thì tab "Dự án tự do" trống.
    await student.goto(`${home}/showcase`);
    await student.getByRole('article').filter({ hasText: 'Game bấm nút' }).getByRole('link', { name: /Xem và chơi/ }).click();
    await expect(student.getByRole('heading', { name: 'Game bấm nút', level: 1 })).toBeVisible();
    await expect(student.getByRole('button', { name: 'Remix dự án này' })).toHaveCount(0);
    const friend = await secondStudent(page, browser, center.slug, home);
    await friend.goto(`${home}/showcase`);
    await friend.getByRole('tab', { name: 'Dự án tự do' }).click();
    await expect(friend.getByText('Em chưa remix dự án nào.')).toBeVisible();

    // Bạn remix tác phẩm APP: sang trang dự án tự do với nhãn "Remix từ dự án của ..." (em chưa đặt biệt danh nên nhãn trung tính), chạy được, không tràn màn hình.
    await friend.getByRole('tab', { name: 'Cả phòng' }).click();
    await friend.getByRole('article').filter({ hasText: 'Game bấm nút' }).getByRole('link', { name: /Xem và chơi/ }).click();
    await friend.getByRole('button', { name: 'Remix dự án này' }).click();
    await friend.waitForURL(/\/showcase\/free\/[0-9a-f-]{36}$/);
    const freeUrl = friend.url();
    await expect(friend.getByRole('heading', { name: 'Game bấm nút', level: 1 })).toBeVisible();
    await expect(friend.getByText('Remix từ dự án của Bạn nhỏ')).toBeVisible();
    await friend.getByRole('group', { name: /Màn hình Screen1/ }).getByRole('button', { name: 'Bấm vào đây' }).click();
    await expect(friend.getByText('Đã bấm!')).toBeVisible();
    await friend.screenshot({ path: `${testInfo.outputPath('free-app')}.png` });
    expect(await noOverflow(friend)).toBe(true);
    await friend.getByRole('link', { name: 'Xem tác phẩm gốc' }).click();
    await expect(friend.getByRole('heading', { name: 'Game bấm nút', level: 1 })).toBeVisible();

    // Remix lần nữa thì vào lại đúng bản đã có, không thêm bản.
    await friend.getByRole('button', { name: 'Remix dự án này' }).click();
    await friend.waitForURL(freeUrl);

    // Bạn khác (em A) không mở được dự án tự do của bạn qua đường dẫn; tác phẩm gốc hiện số remix cho mọi người.
    await student.goto(freeUrl);
    await expect(student.getByRole('heading', { name: 'Không tìm thấy dự án' })).toBeVisible();
    await student.goto(`${home}/showcase`);
    await expect(student.getByRole('article').filter({ hasText: 'Game bấm nút' }).getByText('1 lượt remix')).toBeVisible();
    await student.getByRole('tab', { name: 'Của em' }).click();
    await expect(student.getByRole('article').filter({ hasText: 'Game bấm nút' }).getByText('1 lượt remix')).toBeVisible();

    // Trần số dự án tự do: đặt 1 thì remix thêm bị từ chối với lời nhắn thân thiện (không tạo bản nào).
    setSetting('showcase.free_projects_max', '1');
    await friend.goto(`${home}/showcase`);
    await friend.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByRole('link', { name: /Xem và chơi/ }).click();
    await friend.getByRole('button', { name: 'Remix dự án này' }).click();
    await expect(friend.getByText('Em đã có nhiều dự án tự do rồi.')).toBeVisible();
    await expect(friend).toHaveURL(/\/showcase\/[0-9a-f-]{36}$/);

    // Xoá dự án tự do (có hỏi lại) thì có chỗ cho dự án Sân khấu Khối: chạy trong trình chạy cách ly. Sau khi xoá không có lượt tải lại dự án vừa xoá (không nháy "không tìm thấy").
    await friend.goto(freeUrl);
    await expect(friend.getByRole('heading', { name: 'Game bấm nút', level: 1 })).toBeVisible();
    const freeId = freeUrl.split('/').pop()!;
    const notFound: string[] = [];
    friend.on('response', (response) => {
      if (response.request().method() === 'GET' && response.url().endsWith(`/api/student/free-projects/${freeId}`) && response.status() === 404) notFound.push(response.url());
    });
    await friend.getByRole('button', { name: 'Xoá', exact: true }).click();
    await friend.getByRole('dialog', { name: 'Xoá dự án này?' }).getByRole('button', { name: 'Xoá dự án' }).click();
    await expect(friend.getByText('Em chưa remix dự án nào.')).toBeVisible();
    expect(notFound).toEqual([]);
    await friend.goto(`${home}/showcase`);
    await friend.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByRole('link', { name: /Xem và chơi/ }).click();
    await friend.getByRole('button', { name: 'Remix dự án này' }).click();
    await friend.waitForURL(/\/showcase\/free\/[0-9a-f-]{36}$/);
    await expect(friend.getByText('Remix từ dự án của Bạn nhỏ')).toBeVisible();
    await expect(friend.frameLocator('iframe[title="Sân khấu khối của tác phẩm"]').locator('body')).toBeAttached({ timeout: 30_000 });
    await expect(friend.getByRole('button', { name: 'Cờ xanh: chạy thử' })).toBeVisible({ timeout: 90_000 });
    await friend.screenshot({ path: `${testInfo.outputPath('free-stage')}.png` });
    expect(await noOverflow(friend)).toBe(true);
    const stageUrl = friend.url();

    // Giáo viên ẩn tác phẩm gốc: dự án tự do của bạn tạm đóng (không chạy được, vẫn xoá được); duyệt lại thì mở.
    await page.goto(adminUrl(center.slug, '/showcase'));
    await page.getByRole('tab', { name: 'Đã duyệt' }).click();
    await page.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByRole('button', { name: /^Ẩn/ }).click();
    await friend.goto(`${home}/showcase?tab=free`);
    const frozen = friend.getByRole('article').filter({ hasText: 'Mèo đi dạo' });
    await expect(frozen.getByText('Dự án này tạm đóng')).toBeVisible();
    await expect(frozen.getByRole('link', { name: /Xem và chơi/ })).toHaveCount(0);
    await friend.goto(stageUrl);
    await expect(friend.getByText('Dự án này tạm đóng')).toBeVisible();
    await expect(friend.locator('iframe[title="Sân khấu khối của tác phẩm"]')).toHaveCount(0);
    await page.getByRole('tab', { name: 'Đã ẩn' }).click();
    await page.getByRole('article').filter({ hasText: 'Mèo đi dạo' }).getByRole('button', { name: /^Duyệt/ }).click();
    await friend.goto(stageUrl);
    await expect(friend.getByRole('button', { name: 'Cờ xanh: chạy thử' })).toBeVisible({ timeout: 90_000 });

    // Nút dừng khẩn: tắt thì dự án tự do cũng đóng; mở lại thì còn nguyên.
    setSetting('showcase.enabled', 'false');
    await friend.goto(stageUrl);
    await expect(friend.getByRole('heading', { name: 'Phòng trưng bày đang đóng' })).toBeVisible();
    setSetting('showcase.enabled', 'true');
    await friend.goto(`${home}/showcase?tab=free`);
    await expect(friend.getByRole('article').filter({ hasText: 'Mèo đi dạo' })).toBeVisible();
    await friend.screenshot({ path: `${testInfo.outputPath('free-list')}.png` });
    expect(await noOverflow(friend)).toBe(true);
  } finally {
    setSetting('showcase.enabled', enabled);
    setSetting('showcase.free_projects_max', cap);
  }
});

/** Khung Sân khấu Bé (origin mờ) đã dựng xong dự án: tìm theo đường dẫn `/jr/`, đọc trạng thái trình soạn. */
async function jrPlayed(viewer: Page) {
  await expect(viewer.locator('iframe[title="Sân khấu Bé"]')).toBeVisible({ timeout: 30_000 });
  await expect
    .poll(async () => {
      const frame = viewer.frames().find((f) => /\/jr\/[^/]+\/editor\.html/.test(f.url()));
      if (!frame) return false;
      return frame
        .evaluate(() => {
          const jr = (window as unknown as { ScratchJr?: { stage?: { currentPage?: { sprites?: string } }; isEditable?: () => boolean } }).ScratchJr;
          // Chơi xem: dự án có Mèo và trình soạn KHÔNG cho sửa (chế độ look).
          return Boolean(jr?.stage?.currentPage?.sprites?.includes('Mèo 1')) && jr?.isEditable?.() === false;
        })
        .catch(() => false);
    }, { timeout: 90_000 })
    .toBe(true);
}

test('Sân khấu Bé ở phòng trưng bày: gửi, duyệt, bạn chơi xem được, remix thành dự án tự do (J2)', async ({ page, browser }, testInfo) => {
  test.setTimeout(300_000);
  const enabled = settingValue('showcase.enabled');
  setSetting('showcase.enabled', 'true');
  try {
    const { center, student, home, courseId } = await studentWithCourse(page, browser, 0, false, false, false, false, false, false, false, null, 0, false, false, true);
    const adminOrigin = new URL(page.url()).origin;
    const tree = await (await page.request.get(`${adminOrigin}/api/admin/courses/${courseId}`)).json();
    const jr = (tree.modules[0].lessons[0].activities as { id: string; type: string }[]).find((activity) => activity.type === 'BLOCK_JR')!.id;
    const put = await student.request.put(`${home}/api/student/courses/${courseId}/activities/${jr}/jr/project`, {
      headers: { Origin: home, 'Content-Type': 'application/octet-stream', 'X-Project-Version': '0' },
      data: jrProject(),
    });
    expect(put.ok(), await put.text()).toBeTruthy();
    await share(student, home, 'Mèo đi dạo', 'Mèo nhảy múa');

    // Giáo viên xem trước bằng cùng khung chơi xem rồi duyệt.
    await page.goto(adminUrl(center.slug, '/showcase'));
    await page.getByRole('article').filter({ hasText: 'Mèo nhảy múa' }).getByRole('button', { name: /^Duyệt/ }).click();
    await expect(page.getByText('Không có tác phẩm nào chờ duyệt.')).toBeVisible();

    // Bạn cùng trung tâm mở tác phẩm: Sân khấu Bé chạy ở chế độ chơi xem (không sửa được), không tràn màn hình.
    const friend = await secondStudent(page, browser, center.slug, home);
    await friend.goto(`${home}/showcase`);
    await friend.getByRole('article').filter({ hasText: 'Mèo nhảy múa' }).getByRole('link', { name: /Xem và chơi/ }).click();
    await expect(friend.getByRole('heading', { name: 'Mèo nhảy múa', level: 1 })).toBeVisible();
    await jrPlayed(friend);
    await friend.screenshot({ path: `${testInfo.outputPath('showcase-jr')}.png` });
    expect(await noOverflow(friend)).toBe(true);

    // Remix: sao thành dự án tự do của bạn, chơi xem được ở trang dự án tự do.
    await friend.getByRole('button', { name: 'Remix dự án này' }).click();
    await friend.waitForURL(/\/showcase\/free\/[0-9a-f-]{36}$/);
    await expect(friend.getByText('Remix từ dự án của Bạn nhỏ')).toBeVisible();
    await jrPlayed(friend);
    expect(await noOverflow(friend)).toBe(true);
  } finally {
    setSetting('showcase.enabled', enabled);
  }
});
