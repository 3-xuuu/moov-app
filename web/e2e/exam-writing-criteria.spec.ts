import { expect, test, type Page } from '@playwright/test';
import { grantWritingRuns, resetRateLimits, setSetting, settingValue } from './devDb';
import { studentWithCourse } from './studentFlow';

test.use({ locale: 'vi-VN' });
test.beforeEach(() => resetRateLimits());

/** Chọn điểm của một tiêu chí: nút số là radio ẩn, bấm vào nhãn như người dùng. */
async function mark(page: Page, criterion: RegExp, value: number) {
  await page.getByRole('group', { name: criterion }).locator('label', { hasText: new RegExp(`^${value}$`) }).click();
}

test('đề Viết IELTS General từ mẫu: thiếu đề thì không xuất bản được; giáo viên chấm theo tiêu chí, bài kiểu cũ vẫn chấm bằng một điểm', async ({ page, browser }, testInfo) => {
  test.setTimeout(300_000);
  const saved = { ai: settingValue('ai.enabled'), grade: settingValue('ai.writing_grade_enabled') };
  setSetting('ai.enabled', 'true');
  setSetting('ai.writing_grade_enabled', 'true');
  try {
    const { center, student, home, courseId } = await studentWithCourse(page, browser, 1);
    grantWritingRuns(center.slug, 20);
    const admin = `http://${center.slug}.app.localhost:3000/admin`;
    const origin = new URL(admin).origin;
    const call = async (method: 'post' | 'get', path: string, data?: unknown) => {
      const res = await page.request[method](`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
      expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
      return res.json();
    };

    // Một đề viết kiểu cũ (không chọn dạng đề nên không có bộ tiêu chí): vẫn chấm bằng một điểm.
    let tree = await call('get', `/courses/${courseId}`);
    const moduleId = tree.modules[0].id as string;
    tree = await call('post', `/courses/${courseId}/modules/${moduleId}/lessons`, { title: 'Old style', kind: 'EXAM' });
    const oldLesson = tree.modules[0].lessons.at(-1).id as string;
    await call('post', `/courses/${courseId}/lessons/${oldLesson}/activities`, { type: 'WRITING', title: 'Essay', content: { prompt: [{ type: 'TEXT', markdown: 'Describe your school.' }] } });

    // Một đề email KET soạn tay có dạng đề: chấm theo ba tiêu chí Cambridge.
    tree = await call('post', `/courses/${courseId}/modules/${moduleId}/lessons`, { title: 'KET email', kind: 'EXAM' });
    const ketLesson = tree.modules[0].lessons.at(-1).id as string;
    await call('post', `/courses/${courseId}/lessons/${ketLesson}/activities`, {
      type: 'WRITING',
      title: 'Email',
      content: { prompt: [{ type: 'TEXT', markdown: 'Write an email to your friend Sam. Write 25 words or more.' }], aiGuide: { rubric: 'CAMBRIDGE_A2_KEY', taskType: 'EMAIL' } },
    });

    // Tạo đề từ mẫu ngay trong Studio.
    await page.goto(`${admin}/courses/${courseId}`);
    await page.getByRole('button', { name: 'Tạo đề từ mẫu' }).click();
    const dialog = page.getByRole('dialog', { name: 'Tạo đề từ mẫu' });
    await dialog.getByRole('radio', { name: 'IELTS General' }).check();
    await expect(dialog.getByRole('region', { name: 'Đề sẽ có' })).toContainText('60 phút');
    await expect(dialog.getByLabel('Tên đề')).toHaveValue('IELTS General Viết · Đề số 1');
    await dialog.getByRole('button', { name: 'Tạo đề', exact: true }).click();
    await page.waitForURL(/\/exams\//);
    const examId = page.url().split('/exams/')[1]!.split('?')[0]!;

    // Đề còn trống: nhãn cạnh từng câu, và xuất bản bị chặn kèm lối tới bài thiếu.
    await expect(page.getByText('Còn 2 câu chưa soạn đủ', { exact: false })).toBeVisible();
    await expect(page.getByText('Chưa có đề')).toHaveCount(2);
    await page.getByRole('button', { name: 'Xuất bản khoá' }).click();
    const blocked = page.getByRole('alert').filter({ hasText: 'còn đề chưa soạn xong' });
    await expect(blocked.getByRole('link', { name: 'Mở bài “IELTS General Viết · Đề số 1” (thiếu 2 câu)' })).toBeVisible();

    // Task 1: AI soạn giúp, đọc rồi mới chèn.
    const editor = `${admin}/courses/${courseId}/lessons/${examId}`;
    await page.getByRole('link', { name: 'Task 1' }).click();
    await page.waitForURL(/\/lessons\//);
    const openProps = async () => {
      const tab = page.getByRole('tab', { name: 'Thuộc tính' });
      if (await tab.isVisible()) await tab.click();
    };
    await openProps();
    await page.getByRole('button', { name: 'AI soạn giúp' }).click();
    const compose = page.getByRole('dialog', { name: /AI soạn giúp/ });
    await compose.getByLabel('Chủ đề').fill('a noisy neighbour');
    await compose.getByRole('button', { name: 'Soạn đề nháp' }).click();
    await expect(compose.getByRole('radio', { name: /Đề nháp 1/ })).toBeVisible({ timeout: 90_000 });
    await compose.getByRole('button', { name: 'Chèn vào đề' }).click();
    await expect(page.getByRole('status').filter({ hasText: 'Đã lưu nháp' })).toBeVisible({ timeout: 20_000 });
    await expect(page.getByText('Còn 1 câu chưa soạn đủ', { exact: false })).toBeVisible();
    await expect(page.getByRole('button', { name: 'AI soạn giúp' })).toHaveCount(0);
    // Câu dẫn của mẫu (có số chữ tối thiểu) được giữ lại.
    await expect(page.getByRole('textbox', { name: 'Nội dung chữ' }).first()).toHaveValue(/at least 150 words/);

    // Task 2: tự gõ đề vào đúng khối còn trống.
    const listTab = page.getByRole('tab', { name: 'Bài tập' });
    if (await listTab.isVisible()) await listTab.click();
    await page.getByRole('button', { name: /Task 2/ }).filter({ hasText: 'Task 2' }).click();
    await openProps();
    const empty = page.getByRole('textbox', { name: 'Nội dung chữ' }).nth(1);
    await expect(empty).toHaveValue(/Chưa soạn/);
    await empty.fill('Some people think children should learn to cook at school. Do you agree?');
    await expect(page.getByText('Còn 1 câu chưa soạn đủ', { exact: false })).toHaveCount(0, { timeout: 20_000 });

    await page.goto(editor);
    await page.getByRole('button', { name: 'Xuất bản', exact: true }).click();
    await expect(page.getByText('Đã xuất bản bản 2.')).toBeVisible({ timeout: 20_000 });

    // Học sinh làm hai đề.
    const sit = async (exam: string, answers: string[], short: boolean) => {
      await student.goto(`${home}/exams`);
      await student.getByRole('listitem').filter({ hasText: exam }).getByRole('link', { name: 'Xem đề' }).click();
      await student.getByRole('button', { name: 'Bắt đầu thi' }).click();
      await expect(student.getByRole('timer')).toBeVisible();
      // Phòng viết hiện từng bài; điện thoại có thêm hai tab Đề bài, Bài viết.
      for (const [index, answer] of answers.entries()) {
        if (index > 0) await student.getByRole('button', { name: `Sang Task ${index + 1}` }).click();
        const writeTab = student.getByRole('tab', { name: 'Bài viết' });
        if (await writeTab.isVisible()) await writeTab.click();
        await student.getByRole('textbox', { name: 'Bài viết của em' }).fill(answer);
      }
      await expect(student.getByText(/Đã lưu lúc/).filter({ visible: true }).first()).toBeVisible();
      await student.getByRole('button', { name: 'Nộp bài' }).filter({ visible: true }).click();
      // Bài còn thiếu chữ thì hỏi lại; đề cũ không đòi số chữ thì nộp luôn.
      if (short) await student.getByRole('alertdialog').getByRole('button', { name: 'Vẫn nộp' }).click();
      // Đề IELTS và đề không có thang điểm ghi câu chờ chấm khác nhau.
      await expect(student.getByText(/chờ (giáo viên )?chấm/i).first()).toBeVisible({ timeout: 20_000 });
    };
    await sit('IELTS General Viết', ['Dear Sir, my neighbour plays music all night.', 'I agree because cooking is a useful skill.'], true);
    await sit('Old style', ['My school is small and green.'], false);
    await sit('KET email', ['Hi Sam, I can come on Saturday. I will bring a cake and we can play in the park. See you soon!'], true);

    // Hàng chờ: lọc IELTS, cũ nhất trước, thấy số chữ so với tối thiểu; bộ lọc nằm trên URL.
    await page.goto(`${admin}/exam-writings`);
    const rows = page.getByRole('list', { name: 'Chờ chấm' }).getByRole('listitem');
    await expect(rows).toHaveCount(4);
    await page.getByRole('button', { name: /^IELTS 2$/ }).click();
    await expect(rows).toHaveCount(2);
    await expect(page).toHaveURL(/system=IELTS/);
    await expect(rows.first()).toContainText('Task 1');
    await expect(rows.first()).toContainText('/ 150');
    await expect(rows.first()).toContainText('Thiếu');
    await rows.first().getByRole('button', { name: /^Chấm bài của/ }).click();

    // Task 1: xem bản AI nháp. Cổng AI giả luôn trả tiêu chí kiểu Cambridge: không khớp bộ IELTS nên chỉ để xem, không điền được.
    // Trung tâm trả bằng lượt: ghi rõ lần này dùng bao nhiêu, chấm xong số còn lại giảm đúng (IELTS 3 lượt).
    await page.getByRole('tab', { name: 'AI chấm nháp' }).click();
    await expect(page.getByText('Lần chấm này dùng 3 lượt. Trung tâm còn 20 lượt.')).toBeVisible();
    await page.getByRole('button', { name: 'Chấm nháp' }).click();
    await expect(page.getByText('Còn lỗi động từ.')).toBeVisible({ timeout: 60_000 });
    await expect(page.getByText('Trung tâm còn 17 lượt.', { exact: false })).toBeVisible();
    await page.screenshot({ path: testInfo.outputPath('cham-nhap.png') });
    await expect(page.getByRole('button', { name: /^Dùng/ })).toHaveCount(0);
    await page.getByRole('tab', { name: 'Điểm của bạn' }).click();
    await mark(page, /Task Achievement/, 6);
    await mark(page, /Coherence and Cohesion/, 7);
    await mark(page, /Lexical Resource/, 6);
    await mark(page, /Grammar/, 6);
    const computed = page.getByRole('status', { name: 'Điểm tính sẵn' });
    await expect(computed).toContainText('6,5');
    await expect(computed).toContainText('(6 + 7 + 6 + 6) : 4 = 6,25, làm tròn tới 0,5');
    await expect(computed).toContainText('Band Viết có sau khi lưu cả hai Task');
    await page.getByRole('button', { name: 'Lưu, sang Task 2' }).click();

    // Task 2: chấm bằng bàn phím. Chưa đủ tiêu chí thì chưa lưu được.
    await expect(page.getByRole('button', { name: /Task 2 · đang chấm/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /Task 1 · đã lưu/ })).toContainText('6,5');
    await expect(page.getByRole('button', { name: 'Lưu điểm', exact: true })).toBeDisabled();
    await page.getByRole('tab', { name: 'Điểm của bạn' }).click();
    const first = page.getByRole('group', { name: /Task Response/ }).getByRole('radio').first();
    await first.focus();
    for (const key of ['7', 'w', '7', 'e', '6', 'r', '6']) {
      await page.keyboard.press(key);
      // Phím chữ chuyển tiêu điểm sang tiêu chí ở khung hình sau.
      await page.evaluate(() => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done))));
    }
    await expect(computed).toContainText('(7 + 7 + 6 + 6) : 4 = 6,5');
    await expect(computed).toContainText('Band Viết khi lưu: (6,5 + 2 × 6,5) : 3 = 6,5, làm tròn 6,5');
    await page.getByLabel('Nhận xét cho học sinh (tuỳ chọn)').fill('Good ideas, fix the grammar.');
    await page.getByRole('button', { name: 'Lưu điểm', exact: true }).click();
    await expect(page.getByText('Đã lưu Task 2: 6,5.')).toBeVisible();

    await page.getByRole('button', { name: 'Danh sách' }).click();
    await expect(page.getByText('Không có bài viết nào chờ chấm.')).toBeVisible();
    // Không còn bài IELTS nào: bấm chấm lần lượt thì vẫn chỉ một câu báo, không im lặng.
    await page.getByRole('button', { name: 'Chấm lần lượt từ bài cũ nhất' }).click();
    await expect(page.getByText('Không có bài viết nào chờ chấm.')).toHaveCount(1);
    await page.getByRole('button', { name: /^Tất cả/ }).click();
    await expect(rows).toHaveCount(2);

    // KET: điền các điểm AI khớp bộ tiêu chí, tự chấm tiêu chí còn lại, rồi mới lưu.
    await rows.filter({ hasText: 'KET email' }).getByRole('button', { name: /^Chấm bài của/ }).click();
    await page.getByRole('tab', { name: 'AI chấm nháp' }).click();
    await page.getByRole('button', { name: 'Chấm nháp' }).click();
    await page.getByRole('button', { name: 'Dùng cả 2 điểm' }).click({ timeout: 60_000 });
    await expect(page.getByRole('button', { name: 'Lưu điểm', exact: true })).toBeDisabled();
    await mark(page, /Organisation/, 3);
    await expect(computed).toContainText('/ 15');
    await page.getByRole('button', { name: 'Lưu điểm', exact: true }).click();
    await expect(page.getByText('Đã lưu Bài 1: 10/15.')).toBeVisible();

    // Bài kiểu cũ: một ô điểm theo thang của đề.
    await page.getByRole('button', { name: 'Danh sách' }).click();
    await expect(rows).toHaveCount(1);
    await rows.first().getByRole('button', { name: /^Chấm bài của/ }).click();
    await page.getByLabel('Điểm (0 đến 100)').fill('80');
    await page.getByRole('button', { name: 'Lưu điểm', exact: true }).click();
    await expect(page.getByText('Đã lưu Bài 1: 80.')).toBeVisible();

    await page.getByRole('button', { name: 'Danh sách' }).click();
    await page.getByRole('tab', { name: 'Đã chấm' }).click();
    await expect(page.getByRole('list', { name: 'Đã chấm' }).getByRole('listitem')).toHaveCount(4);

    // Học sinh thấy band Viết = (6,5 + 2 x 6,5) : 3.
    await student.goto(`${home}/exams`);
    await expect(student.getByRole('listitem').filter({ hasText: 'IELTS General Viết' })).toContainText('Band 6.5');
  } finally {
    setSetting('ai.enabled', saved.ai);
    setSetting('ai.writing_grade_enabled', saved.grade);
  }
});
