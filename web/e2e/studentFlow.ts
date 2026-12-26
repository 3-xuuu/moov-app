import { expect, type Browser, type Page } from '@playwright/test';
import { availableCodes, grantCredits, latestOtp } from './devDb';
import { ownerOfNewCenter, unique } from './helpers';

/**
 * Trung tâm mới, một khoá 1 chặng 1 bài `questions` câu trắc nghiệm (đáp án đúng luôn là "Blue"), một học sinh đã kích hoạt mã và
 * đăng nhập. Dùng chung cho các e2e của app học sinh cần "một em đã có khoá".
 */
export async function studentWithCourse(page: Page, browser: Browser, questions = 5, withFlashcards = false, withHints = false, withSpeaking: boolean | string = false, withCodeGrid = false, withIelts = false, withCodeText: 'PYTHON' | 'JAVASCRIPT' | false = false, withAppBuilder = false, world: string | null = null, extraModules = 0, withVietnamese = false, withStage = false, withJr = false) {
  const center = await ownerOfNewCenter(page);
  grantCredits(center.slug, 10);
  const origin = new URL(page.url()).origin;
  const post = async (path: string, data: unknown) => {
    const res = await page.request.post(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
    expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    return res.json();
  };
  const course = await post('/courses', { title: 'Cambridge Movers' });
  let tree = await post(`/courses/${course.id}/modules`, { title: 'Unit 1' });
  tree = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'Colours', kind: 'STANDARD' });
  if (withFlashcards) {
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'FLASHCARD',
      title: 'Animals',
      content: { cards: [{ front: 'giraffe', back: 'hươu cao cổ' }, { front: 'zebra', back: 'ngựa vằn' }] },
    });
  }
  if (withCodeGrid) {
    // Bài lập trình Robot (B24): đi tới, nhặt xu, đi tới đích; lời giải mẫu 3 khối, mốc 3 sao là 3 khối.
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'CODE_GRID',
      title: 'Robot nhặt xu',
      content: {
        prompt: [{ type: 'TEXT', markdown: 'Giúp Robot nhặt xu rồi về đích.' }],
        rows: ['>o*'],
        allowedBlocks: ['FORWARD', 'PICK', 'REPEAT'],
        maxBlocks: 6,
        starBlocks: 3,
        sampleSolution: [{ id: 'a', type: 'FORWARD' }, { id: 'b', type: 'PICK' }, { id: 'c', type: 'FORWARD' }],
        explanation: 'Đi tới ô có xu, nhặt, rồi đi tiếp tới đích.',
      },
    });
  }
  if (withAppBuilder) {
    // Xưởng App (B28): dự án mẫu có nút và nhãn, bấm nút đổi chữ của nhãn; rubric đòi thêm một Hẹn giờ.
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'APP_BUILDER',
      title: 'App đếm',
      content: {
        prompt: [{ type: 'TEXT', markdown: 'Làm app có nút, nhãn và một hẹn giờ.' }],
        design: {
          components: [
            { id: 'Button1', type: 'Button', parent: null, props: { Text: 'Bấm vào đây' } },
            { id: 'Label1', type: 'Label', parent: null, props: { Text: 'Chưa bấm', FontSize: 24 } },
          ],
        },
        blocks: [{ type: 'event', component: 'Button1', event: 'Click', body: [{ type: 'set_prop', component: 'Label1', prop: 'Text', value: { type: 'text', value: 'Đã bấm!' } }] }],
        rubric: { requiredComponents: ['Button', 'Label', 'Timer'], requiredEvents: ['Button.Click'], minBlocks: 3 },
        imageMediaIds: [],
        audioMediaIds: [],
        explanation: 'Thêm một Hẹn giờ ở tab Thiết kế.',
      },
    });
  }
  if (withStage) {
    // Sân khấu Khối (Nhóm 9, S2): không có dự án mẫu (em mở sân khấu trống); rubric đòi sprite Sprite1, khối đi, sự kiện cờ xanh và ít nhất 2 khối.
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'BLOCK_STAGE',
      title: 'Cho mèo đi',
      content: {
        prompt: [{ type: 'TEXT', markdown: 'Khi bấm cờ xanh, cho nhân vật đi 10 bước.' }],
        rubric: { requiredSprites: ['Sprite1'], requiredOpcodes: ['motion_movesteps'], requiredEvents: ['event_whenflagclicked'], minBlocks: 2 },
        explanation: 'Dùng khối khi bấm cờ xanh rồi khối đi.',
      },
    });
  }
  if (withJr) {
    // Sân khấu Bé (Nhóm 10, J2): không có dự án mẫu (em mở trang trống); rubric đòi 1 nhân vật, 1 trang, khối cờ xanh và khối đi, ít nhất 3 khối.
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'BLOCK_JR',
      title: 'Mèo đi dạo',
      content: {
        prompt: [{ type: 'TEXT', markdown: 'Khi bấm cờ xanh, cho Mèo đi sang phải.' }],
        rubric: { minSprites: 1, minPages: 1, requiredOpcodes: ['onflag', 'forward'], minBlocks: 3 },
        explanation: 'Ghép khối cờ xanh rồi khối đi sang phải.',
      },
    });
  }
  if (withCodeText) {
    // Bài lập trình bằng chữ (B27): cộng hai số; hai test hiện, một test ẩn.
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'CODE_TEXT',
      title: 'Cộng hai số',
      content: {
        prompt: [{ type: 'TEXT', markdown: 'Đọc hai số nguyên rồi in tổng của chúng.' }],
        language: withCodeText,
        starterCode: '',
        timeLimitSeconds: 2,
        tests: [
          { id: 't1', input: '2 3', expected: '5' },
          { id: 't2', input: '10 20', expected: '30' },
          { id: 't3', input: '500 500', expected: '1000', hidden: true },
        ],
        sampleSolution: 'print(1)',
        explanation: 'Cộng hai số a và b rồi in a + b.',
      },
    });
  }
  if (withSpeaking) {
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'SPEAKING',
      title: 'Read aloud',
      content: { sentences: [{ id: 's1', text: typeof withSpeaking === 'string' ? withSpeaking : 'The giraffe is tall' }] },
    });
  }
  for (let i = 1; i <= questions; i++) {
    await post(`/courses/${course.id}/lessons/${tree.modules[0].lessons[0].id}/activities`, {
      type: 'MCQ',
      title: `Question ${i}`,
      hintEnabled: withHints,
      content: { prompt: [{ type: 'TEXT', markdown: `Pick blue (${i})` }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
    });
  }
  let examLessonId: string | null = null;
  if (withIelts) {
    // Đề IELTS (B25): ba phần Listening (bài đọc kèm câu con), Reading, Writing; giờ riêng từng phần và bảng quy đổi sang band.
    const withExam = await post(`/courses/${course.id}/modules/${tree.modules[0].id}/lessons`, { title: 'IELTS mock', kind: 'EXAM' });
    examLessonId = withExam.modules[0].lessons[withExam.modules[0].lessons.length - 1].id as string;
    await post(`/courses/${course.id}/lessons/${examLessonId}/activities`, {
      type: 'PASSAGE',
      title: 'Listening 1',
      points: 2,
      section: 'Listening',
      content: {
        blocks: [{ type: 'TEXT', markdown: 'The giraffe is the tallest land animal.' }],
        questions: [
          { id: 'q1', kind: 'MCQ', prompt: 'Which animal is the tallest?', options: [{ id: 'a', text: 'Giraffe', correct: true }, { id: 'b', text: 'Cat' }] },
          { id: 'q2', kind: 'TFNG', prompt: 'Giraffes live in Asia.', answer: 'FALSE' },
        ],
      },
    });
    await post(`/courses/${course.id}/lessons/${examLessonId}/activities`, {
      type: 'MCQ',
      title: 'Reading 1',
      points: 1,
      section: 'Reading',
      content: { prompt: [{ type: 'TEXT', markdown: 'Pick blue' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
    });
    await post(`/courses/${course.id}/lessons/${examLessonId}/activities`, {
      type: 'WRITING',
      title: 'Writing task',
      section: 'Writing',
      content: { prompt: [{ type: 'TEXT', markdown: 'Describe your city.' }], maxWords: 150 },
    });
    const config = await page.request.put(`${origin}/api/admin/courses/${course.id}/lessons/${examLessonId}/exam-config`, {
      headers: { Origin: origin },
      data: {
        sections: [{ name: 'Listening', minutes: 10 }, { name: 'Reading', minutes: 10 }, { name: 'Writing', minutes: 10 }],
        scoreScale: 'IELTS_BAND',
        scoreTable: { Listening: [{ min: 0, score: 0 }, { min: 1, score: 5 }, { min: 2, score: 7 }], Reading: [{ min: 0, score: 0 }, { min: 1, score: 6 }] },
      },
    });
    expect(config.ok(), await config.text()).toBeTruthy();
  }
  // Thế giới của khoá (bản đồ phòng của Lâu Đài, C7) và thêm chặng (mỗi chặng một bài một câu) để có phòng chưa mở.
  if (world) {
    const patched = await page.request.patch(`${origin}/api/admin/courses/${course.id}`, { headers: { Origin: origin }, data: { title: 'Cambridge Movers', world } });
    expect(patched.ok(), await patched.text()).toBeTruthy();
  }
  for (let m = 1; m <= extraModules; m++) {
    const withModule = await post(`/courses/${course.id}/modules`, { title: `Unit ${m + 1}` });
    const moduleId = withModule.modules[withModule.modules.length - 1].id as string;
    const withLesson = await post(`/courses/${course.id}/modules/${moduleId}/lessons`, { title: `Extra ${m}`, kind: 'STANDARD' });
    const lessons = withLesson.modules[withLesson.modules.length - 1].lessons;
    await post(`/courses/${course.id}/lessons/${lessons[lessons.length - 1].id}/activities`, {
      type: 'MCQ',
      title: `Extra question ${m}`,
      content: { prompt: [{ type: 'TEXT', markdown: 'Pick blue' }], options: [{ id: 'a', text: 'Blue', correct: true }, { id: 'b', text: 'Green' }] },
    });
  }
  if (withVietnamese) {
    // Khoá nhiều ngôn ngữ (V83): thêm tiếng Việt cho tên khoá và mọi câu hỏi (cùng khung: id lựa chọn và đáp án đúng giữ nguyên).
    await post(`/courses/${course.id}/languages`, { language: 'vi' });
    const put = async (path: string, data: unknown) => {
      const res = await page.request.put(`${origin}/api/admin${path}`, { headers: { Origin: origin }, data });
      expect(res.ok(), `${path}: ${res.status()} ${await res.text()}`).toBeTruthy();
    };
    await put(`/courses/${course.id}/texts/vi`, { title: 'Cambridge Movers bản Việt' });
    const full = await (await page.request.get(`${origin}/api/admin/courses/${course.id}`)).json();
    for (const [index, activity] of (full.modules[0].lessons[0].activities as { id: string }[]).entries()) {
      await put(`/courses/${course.id}/activities/${activity.id}/texts/vi`, {
        title: `Câu hỏi ${index + 1}`,
        content: { prompt: [{ type: 'TEXT', markdown: `Chọn màu xanh (${index + 1})` }], options: [{ id: 'a', text: 'Xanh dương', correct: true }, { id: 'b', text: 'Xanh lá' }] },
      });
    }
  }
  await post(`/courses/${course.id}/publish`, {});
  const batch = await page.request.post(`${origin}/api/admin/code-batches`, {
    headers: { Origin: origin },
    data: { courseId: course.id, quantity: 1, durationMonths: 3, validityFrom: 'ACTIVATION', requestId: crypto.randomUUID() },
  });
  expect(batch.ok()).toBeTruthy();
  const [code] = availableCodes(center.slug);

  const email = `${unique('hs')}@example.com`;
  const student = await (await browser.newContext({ locale: 'vi-VN', permissions: ['microphone'], viewport: page.viewportSize() ?? { width: 390, height: 844 } })).newPage();
  const home = `http://${center.slug}.app.localhost:3000`;
  await student.goto(`${home}/activate?code=${code}`);
  await student.getByLabel('Email', { exact: true }).fill(email);
  await student.getByRole('button', { name: 'Gửi mã' }).click();
  await student.getByLabel('Mã 6 số').fill(latestOtp(email));
  await student.getByRole('button', { name: 'Đăng nhập' }).click();
  await student.getByLabel(/Tôi đồng ý/).check();
  await student.getByRole('button', { name: 'Kích hoạt', exact: true }).click();
  // Khoá có hai ngôn ngữ: dừng ở màn kích hoạt xong, vì ô "Học bằng" chỉ hỏi ở đó.
  if (!withVietnamese) {
    await student.getByRole('link', { name: 'Vào thế giới' }).click();
    await student.getByRole('button', { name: 'Vào bản đồ học' }).click();
  }
  return { center, student, home, email, courseId: course.id as string, examLessonId };
}

/** Lần đầu vào bản đồ có hộp truyện mở đầu che nút: bỏ qua nó mỗi khi hiện. */
export async function skipIntro(student: Page) {
  const intro = student.getByRole('dialog', { name: 'Truyện mở đầu của khoá học' });
  await student.addLocatorHandler(intro, () => intro.getByRole('button', { name: 'Bỏ qua' }).click());
}

/** Làm đúng hết các câu của bài đầu (khoá của `studentWithCourse`) tới màn hoàn thành. */
export async function finishLesson(student: Page, home: string, questions = 5) {
  await skipIntro(student);
  await student.goto(`${home}/map`);
  await student.getByRole('link', { name: 'Bắt đầu học' }).click();
  for (let i = 1; i <= questions; i++) {
    await student.getByRole('radio', { name: 'Blue' }).check();
    await student.getByRole('button', { name: 'Kiểm tra đáp án' }).click();
    await expect(student.getByRole('status').filter({ hasText: 'Chính xác' })).toBeVisible();
    await student.getByRole('button', { name: i === questions ? 'Hoàn thành bài học' : 'Tiếp tục' }).click();
  }
  await expect(student.getByRole('heading', { name: 'Hoàn thành bài học!' })).toBeVisible();
}
