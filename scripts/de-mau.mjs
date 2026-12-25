// Đề mẫu luyện Nói, Viết (Nhóm 15): kiểm file trong docs/de-mau và đưa vào một trung tâm ở dạng BẢN NHÁP.
//   node scripts/de-mau.mjs check
//   node scripts/de-mau.mjs apply --base https://<slug>.<tên-miền> --course <id> --module <id> --cookie-file <file> [--only TEMPLATE-n] [--dry-run]
// Chỉ dùng thư viện có sẵn của Node (từ bản 20).
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';

export const DATA_DIR = join(dirname(fileURLToPath(import.meta.url)), '..', 'docs', 'de-mau');
export const SETS = [1, 2];

// ── Bảng cấu trúc ────────────────────────────────────────────────────────────
// NGUỒN: api/src/main/java/com/moovpark/moovapp/content/internal/PracticeTemplates.java (số câu, dạng, giây, câu dẫn) và
// PracticeTemplateService.java (nội dung JSON từng loại câu). Sửa hai file đó thì sửa ở đây; test so câu dẫn và tên mẫu với file Java.

export const PLACEHOLDER = '[Chưa soạn: viết đề ở đây]';

const MOVERS = 'CAMBRIDGE_A1_MOVERS';
const FLYERS = 'CAMBRIDGE_A2_FLYERS';
const KET = 'CAMBRIDGE_A2_KEY';
const PET = 'CAMBRIDGE_B1_PRELIMINARY';
const IELTS = 'IELTS_ACADEMIC';
const TOEIC = 'TOEIC_SW';

const times = (count, question) => Array.from({ length: count }, () => ({ ...question }));
const writing = (rubric, taskType, lead, picture = false) => ({ type: 'WRITING', rubric, taskType, lead, picture });
const talk = (rubric, taskType, prep, seconds, lead, picture = false) => ({ type: 'TALK', rubric, taskType, prep, talk: seconds, lead, picture });
const readAloud = (lead) => ({ type: 'SPEAKING', rubric: TOEIC, taskType: 'TOEIC_S_READ_ALOUD', lead, picture: false });
const respond = (taskType, firstPrep, lead) => [talk(TOEIC, taskType, firstPrep, 15, lead), talk(TOEIC, taskType, 3, 15, lead), talk(TOEIC, taskType, 3, 30, lead)];

const task2 = 'Give your opinion on the topic below and support it with reasons and examples. Write at least 250 words.';
const movers = (taskType, lead) => times(2, writing(MOVERS, taskType, lead, true));

export const TEMPLATES = {
  MOVERS_WRITING: [
    ...movers('MOVERS_COMPLETE_SENTENCE', 'Look at the picture. Finish the sentence.'),
    ...movers('MOVERS_ANSWER_QUESTION', 'Look at the picture. Answer the question.'),
    ...movers('MOVERS_WRITE_SENTENCE', 'Look at the picture. Write one sentence about it.'),
  ],
  FLYERS_WRITING: [writing(FLYERS, 'PICTURE_STORY', 'Look at the pictures and write the story. Write 20 words or more.', true)],
  KET_WRITING: [
    writing(KET, 'EMAIL', 'Read the message below and write your reply. Write 25 words or more.'),
    writing(KET, 'PICTURE_STORY', 'Look at the pictures and write the story they show. Write 35 words or more.', true),
  ],
  PET_WRITING: [
    writing(PET, 'EMAIL', 'Read the email below and write your answer. Write 100 words or more.'),
    writing(PET, 'ARTICLE', 'Read the notice below and write your article. Write 100 words or more.'),
  ],
  IELTS_WRITING_ACADEMIC: [
    writing('IELTS_ACADEMIC', 'IELTS_TASK_1', 'Describe the main features of the figure below and compare them where it helps. Write at least 150 words.', true),
    writing('IELTS_ACADEMIC', 'IELTS_TASK_2', task2),
  ],
  IELTS_WRITING_GENERAL: [
    writing('IELTS_GENERAL', 'IELTS_TASK_1', 'Write a letter for the situation below. Write at least 150 words.'),
    writing('IELTS_GENERAL', 'IELTS_TASK_2', task2),
  ],
  TOEIC_WRITING: [
    ...times(5, writing(TOEIC, 'TOEIC_W_PICTURE_SENTENCE', 'Write one sentence about the picture. Use the two words or phrases given.', true)),
    ...times(2, writing(TOEIC, 'TOEIC_W_WRITTEN_REQUEST', 'Read the email below and write a reply.')),
    writing(TOEIC, 'TOEIC_W_OPINION_ESSAY', 'Give your opinion on the question below and support it with reasons and examples. Write at least 300 words.'),
  ],
  MOVERS_SPEAKING: [
    talk(MOVERS, 'DESCRIBE_PICTURE', 10, 60, 'Look at the two pictures. They are not the same. Say what is different.', true),
    talk(MOVERS, 'TELL_STORY', 15, 60, 'Look at the pictures. Tell the story, starting with the first one.', true),
    ...times(4, talk(MOVERS, 'ANSWER_QUESTION', 0, 20, 'Read the question and say your answer.')),
  ],
  FLYERS_SPEAKING: [
    talk(FLYERS, 'DESCRIBE_PICTURE', 10, 60, 'Look at the two pictures and find what is different. Talk about each difference.', true),
    talk(FLYERS, 'TELL_STORY', 15, 90, 'These pictures make a story. Look at them, then tell it from the beginning to the end.', true),
    ...times(4, talk(FLYERS, 'ANSWER_QUESTION', 0, 20, 'Answer the question. Say as much as you can.')),
  ],
  KET_SPEAKING: [
    ...times(4, talk(KET, 'ANSWER_QUESTION', 0, 20, 'Answer the question about you in full sentences.')),
    talk(KET, 'DESCRIBE_PICTURE', 10, 60, 'Look at the picture. Say what you can see and what the people are doing.', true),
    ...times(2, talk(KET, 'DISCUSSION', 0, 45, 'Say what you think about the question below and explain why.')),
  ],
  PET_SPEAKING: [
    ...times(4, talk(PET, 'ANSWER_QUESTION', 0, 30, 'Answer the question and add a reason or an example.')),
    talk(PET, 'DESCRIBE_PICTURE', 10, 60, 'Describe the photo. Talk about the place, the people and what is happening.', true),
    talk(PET, 'DISCUSSION', 20, 90, 'Read the situation below. Talk about each choice, then say which one is best and why.'),
    ...times(2, talk(PET, 'DISCUSSION', 0, 45, 'Give your opinion on the question below and explain your reasons.')),
  ],
  IELTS_SPEAKING: [
    ...times(4, talk(IELTS, 'IELTS_PART_1', 0, 30, 'Answer the question about your own life and experience.')),
    talk(IELTS, 'IELTS_PART_2', 60, 120, 'Talk about the topic on the card. You have one minute to prepare and up to two minutes to speak. Use the points to help you.'),
    ...times(4, talk(IELTS, 'IELTS_PART_3', 0, 60, 'Discuss the question below. Give your view and support it with reasons and examples.')),
  ],
  TOEIC_SPEAKING: [
    ...times(2, readAloud('Read each sentence aloud. Speak clearly and at a natural speed.')),
    ...times(2, talk(TOEIC, 'TOEIC_S_DESCRIBE_PICTURE', 45, 30, 'Describe the picture in as much detail as you can.', true)),
    ...respond('TOEIC_S_RESPOND', 3, 'Answer the question below. Use the whole speaking time.'),
    ...respond('TOEIC_S_RESPOND_WITH_INFO', 45, 'Use the information below to answer the question.'),
    talk(TOEIC, 'TOEIC_S_OPINION', 45, 60, 'State your opinion on the question below and support it with reasons or examples.'),
  ],
};

// ── Dựng nội dung bài ────────────────────────────────────────────────────────

const text = (markdown) => ({ type: 'TEXT', markdown });

/** Nội dung câu TRỐNG đúng như PracticeTemplateService tạo. Chỉ dùng cho test và --dry-run; `apply` điền vào nội dung máy chủ trả về. */
export function skeleton(question) {
  if (question.type === 'WRITING') {
    const aiGuide = { rubric: question.rubric, taskType: question.taskType };
    if (question.picture) aiGuide.visualFacts = PLACEHOLDER;
    return { prompt: [text(question.lead), text(PLACEHOLDER)], aiGuide };
  }
  if (question.type === 'SPEAKING') {
    return { prompt: [text(question.lead)], sentences: ['một', 'hai', 'ba', 'bốn'].map((word, i) => ({ id: `s${i + 1}`, text: `${PLACEHOLDER} (câu ${word})` })) };
  }
  const content = { rubric: question.rubric, taskType: question.taskType, prompt: [text(question.lead), text(PLACEHOLDER)], prepSeconds: question.prep, talkSeconds: question.talk };
  if (question.taskType === 'IELTS_PART_2') content.cues = times(4, {}).map(() => PLACEHOLDER);
  if (question.taskType === 'TOEIC_S_RESPOND_WITH_INFO') content.info = [text(PLACEHOLDER)];
  if (question.picture) content.visualFacts = PLACEHOLDER;
  return content;
}

/** Thay đúng những chỗ còn chữ chưa soạn bằng dữ liệu của file mẫu. Ném lỗi nếu chỗ cần điền không còn trống: không ghi đè chữ giáo viên đã sửa. */
export function fill(content, question, data) {
  const out = structuredClone(content);
  const blank = (value, where) => {
    if (typeof value !== 'string' || !value.includes(PLACEHOLDER)) throw new Error(`Chỗ "${where}" không còn trống, không ghi đè.`);
  };
  const fillBlock = (blocks, markdown, where) => {
    const block = (blocks ?? []).find((b) => b.type === 'TEXT' && b.markdown.includes(PLACEHOLDER));
    blank(block?.markdown, where);
    block.markdown = markdown;
  };
  if (question.type === 'SPEAKING') {
    if (out.sentences?.length !== data.sentences.length) throw new Error('Số câu đọc to của máy chủ khác file mẫu.');
    out.sentences.forEach((sentence, i) => {
      blank(sentence.text, `câu đọc to ${i + 1}`);
      sentence.text = data.sentences[i];
    });
    return out;
  }
  fillBlock(out.prompt, data.task, 'đề');
  if (question.type === 'WRITING') {
    if (data.requiredPoints) out.aiGuide.contentPoints = [...data.requiredPoints];
    if (question.picture) {
      blank(out.aiGuide.visualFacts, 'mô tả tranh');
      out.aiGuide.visualFacts = data.visualFacts;
    }
    return out;
  }
  if (data.cues) out.cues = [...data.cues];
  if (data.info) fillBlock(out.info, data.info, 'thông tin cho sẵn');
  if (question.picture) {
    blank(out.visualFacts, 'mô tả tranh');
    out.visualFacts = data.visualFacts;
  }
  return out;
}

// ── Kiểm file ────────────────────────────────────────────────────────────────

/** Trường được phép và bắt buộc của một câu. */
function fieldsOf(question) {
  if (question.type === 'SPEAKING') return { required: ['sentences'], optional: [] };
  const required = ['task'];
  const optional = [];
  if (question.picture) required.push('visualFacts', 'imageBrief');
  if (question.taskType === 'IELTS_PART_2') required.push('cues');
  if (question.taskType === 'TOEIC_S_RESPOND_WITH_INFO') required.push('info');
  const needsPoints = ['EMAIL', 'PICTURE_STORY', 'ARTICLE', 'TOEIC_W_PICTURE_SENTENCE', 'TOEIC_W_WRITTEN_REQUEST'].includes(question.taskType)
    || (question.rubric === 'IELTS_GENERAL' && question.taskType === 'IELTS_TASK_1');
  if (needsPoints) required.push('requiredPoints');
  return { required, optional };
}

/** Số ý bắt buộc [ít nhất, nhiều nhất] theo dạng đề; không ghi là 1 đến 6 (trần của WritingGuide). */
function pointRange(question) {
  if (question.rubric === KET && question.taskType === 'EMAIL') return [3, 3];
  if (question.rubric === PET && question.taskType === 'EMAIL') return [4, 4];
  if (question.rubric === 'IELTS_GENERAL' && question.taskType === 'IELTS_TASK_1') return [3, 3];
  if (question.taskType === 'TOEIC_W_PICTURE_SENTENCE') return [2, 2];
  if (question.taskType === 'TOEIC_W_WRITTEN_REQUEST') return [2, 3];
  return [1, 6];
}

const filled = (value, max) => typeof value === 'string' && value.trim() !== '' && value.length <= max;
const wordCount = (value) => value.trim().split(/\s+/).length;

function checkQuestion(question, data, fail) {
  const { required, optional } = fieldsOf(question);
  for (const key of required) if (data[key] === undefined) fail(`thiếu "${key}"`);
  for (const key of Object.keys(data)) if (!required.includes(key) && !optional.includes(key)) fail(`thừa trường "${key}"`);
  const limits = { task: 4000, info: 4000, visualFacts: 2000, imageBrief: 2000 };
  for (const [key, max] of Object.entries(limits)) if (data[key] !== undefined && !filled(data[key], max)) fail(`"${key}" trống hoặc dài quá ${max} ký tự`);
  // `$...$` bị web hiểu là công thức.
  if (/\$/.test(JSON.stringify(data))) fail('có ký tự $ (web sẽ hiểu là công thức)');

  if (data.requiredPoints !== undefined) {
    const [min, max] = pointRange(question);
    const points = data.requiredPoints;
    if (!Array.isArray(points) || points.length < min || points.length > max) fail(`"requiredPoints" phải có ${min} đến ${max} ý`);
    else if (points.some((p) => !filled(p, 300))) fail('ý bắt buộc trống hoặc dài quá 300 ký tự');
    else if (question.taskType === 'TOEIC_W_PICTURE_SENTENCE') {
      for (const point of points) {
        const word = /"([^"]+)"/.exec(point)?.[1];
        if (!word || !String(data.task).includes(`**${word}**`)) fail(`từ bắt buộc trong "${point}" không có trong đề`);
      }
    } else if (question.rubric === 'IELTS_GENERAL') {
      if (String(data.task).split('\n').filter((line) => line.startsWith('- ')).length !== 3) fail('thư IELTS General phải có đúng 3 gạch đầu dòng');
    }
  }
  if (data.cues !== undefined) {
    if (!Array.isArray(data.cues) || data.cues.length < 3 || data.cues.length > 4) fail('"cues" phải có 3 đến 4 ý');
    else if (data.cues.some((c) => !filled(c, 200))) fail('ý gợi trống hoặc dài quá 200 ký tự');
  }
  if (data.sentences !== undefined) {
    if (!Array.isArray(data.sentences) || data.sentences.length !== 4) fail('phải có đúng 4 câu đọc to');
    else {
      data.sentences.forEach((sentence, i) => {
        if (!filled(sentence, 200)) return fail(`câu đọc to ${i + 1} trống hoặc dài quá 200 ký tự`);
        if (/\d/.test(sentence)) fail(`câu đọc to ${i + 1} có chữ số`);
        if (wordCount(sentence) < 12 || wordCount(sentence) > 25) fail(`câu đọc to ${i + 1} có ${wordCount(sentence)} từ (cần 12 đến 25)`);
      });
    }
  }
}

export function loadSets(dir = DATA_DIR) {
  return Object.keys(TEMPLATES).flatMap((template) => SETS.map((n) => {
    const name = `${template}-${n}`;
    const file = join(dir, `${name}.json`);
    try {
      return { name, template, n, data: JSON.parse(readFileSync(file, 'utf8')) };
    } catch (error) {
      return { name, template, n, error: error.code === 'ENOENT' ? 'thiếu file' : `JSON hỏng: ${error.message}` };
    }
  }));
}

export function check(dir = DATA_DIR) {
  const errors = [];
  const sets = loadSets(dir);
  const sentences = new Map();
  const titles = new Map();
  for (const set of sets) {
    const fail = (message) => errors.push(`${set.name}: ${message}`);
    if (set.error) {
      fail(set.error);
      continue;
    }
    const { data } = set;
    const questions = TEMPLATES[set.template];
    if (data.template !== set.template) fail(`"template" là "${data.template}", tên file là "${set.template}"`);
    if (!filled(data.title, 200)) fail('"title" trống hoặc dài quá 200 ký tự');
    else if (titles.has(data.title)) fail(`trùng tên đề với ${titles.get(data.title)}`);
    else titles.set(data.title, set.name);
    for (const key of Object.keys(data)) if (!['template', 'title', 'questions'].includes(key)) fail(`thừa trường "${key}"`);
    if (JSON.stringify(data).includes('[Chưa soạn')) fail('còn chữ "[Chưa soạn"');
    if (!Array.isArray(data.questions) || data.questions.length !== questions.length) {
      fail(`cần ${questions.length} câu, file có ${data.questions?.length ?? 0}`);
      continue;
    }
    data.questions.forEach((item, i) => {
      checkQuestion(questions[i], item, (message) => fail(`câu ${i + 1}: ${message}`));
      for (const sentence of Array.isArray(item.sentences) ? item.sentences : []) {
        const key = String(sentence).trim().toLowerCase();
        if (sentences.has(key)) fail(`câu ${i + 1}: câu đọc to trùng với ${sentences.get(key)}`);
        else sentences.set(key, `${set.name} câu ${i + 1}`);
      }
    });
    const infos = data.questions.filter((item, i) => questions[i].taskType === 'TOEIC_S_RESPOND_WITH_INFO').map((item) => item.info);
    if (infos.length && new Set(infos).size !== 1) fail('câu 8 đến 10 phải dùng chung một bảng "info"');
    if (set.template === 'IELTS_WRITING_ACADEMIC') checkChart(dir, set, fail);
  }
  const known = new Set(sets.map((set) => `${set.name}.json`));
  for (const file of readdirSync(dir)) if (file.endsWith('.json') && !known.has(file)) errors.push(`${file}: file JSON lạ`);
  return { errors, sets };
}

/** Số ghi trên biểu đồ phải có trong mô tả số liệu. */
function checkChart(dir, set, fail) {
  const file = join(dir, 'hinh', `${set.name}-task1.svg`);
  if (!existsSync(file)) return fail(`thiếu biểu đồ hinh/${set.name}-task1.svg`);
  const facts = String(set.data.questions[0].visualFacts);
  const values = [...readFileSync(file, 'utf8').matchAll(/class="v"[^>]*>([^<]+)</g)].map((match) => match[1]);
  if (!values.length) fail('biểu đồ không có nhãn số');
  for (const value of values) if (!new RegExp(`\\b${value.replace('%', '')}\\b`).test(facts)) fail(`biểu đồ ghi ${value} nhưng visualFacts không có`);
}

// ── Đưa vào trung tâm ────────────────────────────────────────────────────────

/** Nhận cookie jar của `curl -c`, chuỗi `moov_at=...` (hay header Cookie) hoặc riêng giá trị token. Chỉ lấy `moov_at`. */
export function parseCookie(raw) {
  for (const line of raw.split(/\r?\n/)) {
    const fields = line.split('\t');
    if (fields.length === 7 && fields[5] === 'moov_at') return fields[6].trim();
  }
  const pair = /(?:^|[;\s:])moov_at=([^;\s]+)/.exec(raw);
  if (pair) return pair[1];
  const bare = raw.trim();
  if (/^[\w-]+\.[\w-]+\.[\w-]+$/.test(bare)) return bare;
  throw new Error('Không thấy cookie moov_at trong file cookie.');
}

function client(base, token, fetchImpl) {
  return async (method, path, body) => {
    const headers = { Accept: 'application/json', Cookie: `moov_at=${token}`, Origin: base };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    // Không đi theo chuyển hướng: cookie không được tới máy khác.
    const response = await fetchImpl(base + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), redirect: 'manual', signal: AbortSignal.timeout(30_000) });
    const raw = await response.text();
    if (!response.ok) {
      let detail = '';
      try {
        const problem = JSON.parse(raw);
        detail = [problem.code, problem.detail ?? problem.message].filter(Boolean).join(': ');
      } catch {
        // Trang lỗi không phải JSON: chỉ báo mã HTTP.
      }
      const hint = response.status === 401 ? ' (cookie hết hạn: đăng nhập lại rồi lưu cookie mới)' : '';
      throw new Error(`${method} ${path} → HTTP ${response.status} ${detail}${hint}`);
    }
    return raw ? JSON.parse(raw) : null;
  };
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function originOf(base) {
  const url = new URL(base);
  const local = url.hostname === 'localhost' || url.hostname.endsWith('.localhost');
  if (url.protocol !== 'https:' && !(local && url.protocol === 'http:')) throw new Error('--base phải là https:// (http chỉ cho localhost).');
  return url.origin;
}

export async function apply(options, { fetchImpl = fetch, log = console.log, dir = DATA_DIR } = {}) {
  const missing = ['base', 'course', 'module', 'cookie-file'].filter((key) => !options[key]);
  if (missing.length) throw new Error(`Thiếu tham số: ${missing.map((key) => '--' + key).join(', ')}.`);
  const base = originOf(options.base);
  for (const key of ['course', 'module']) if (!UUID.test(options[key])) throw new Error(`--${key} phải là id dạng UUID.`);

  const { errors, sets } = check(dir);
  if (errors.length) throw new Error(`File đề chưa đạt, không đưa lên:\n${errors.join('\n')}`);
  const chosen = options.only ? sets.filter((set) => set.name === options.only) : sets;
  if (!chosen.length) throw new Error(`Không có đề "${options.only}". Tên đề có dạng TEMPLATE-n, ví dụ KET_WRITING-1.`);

  const course = `/api/admin/courses/${options.course}`;
  const createPath = `${course}/modules/${options.module}/lessons/from-practice-template`;

  if (options['dry-run']) {
    log(`CHẠY THỬ, không gọi máy chủ. Đích: ${base}, khoá ${options.course}, chương ${options.module}.`);
    for (const set of chosen) {
      const questions = TEMPLATES[set.template];
      log(`\n${set.name}: "${set.data.title}"`);
      log(`  POST ${createPath} {"template":"${set.template}"}`);
      log(`  GET rồi PUT ${course}/activities/{id}: ${questions.length} câu (bản nháp, không xuất bản)`);
      const pictures = questions.flatMap((question, i) => (question.picture ? [i + 1] : []));
      log(`  Câu sẽ còn thiếu hình: ${pictures.length ? pictures.join(', ') : 'không'}`);
    }
    return { created: 0, skipped: 0 };
  }

  const call = client(base, parseCookie(readFileSync(options['cookie-file'], 'utf8')), fetchImpl);
  const tree = await call('GET', course);
  const module = tree.modules.find((m) => m.id === options.module);
  if (!module) throw new Error('Khoá này không có chương đã chọn.');
  const existing = new Set(module.lessons.map((lesson) => lesson.title));

  let created = 0;
  let skipped = 0;
  for (const set of chosen) {
    if (existing.has(set.data.title)) {
      log(`${set.name}: BỎ QUA, chương đã có bài "${set.data.title}" (muốn tạo lại thì xoá bài đó trong Studio).`);
      skipped += 1;
      continue;
    }
    const questions = TEMPLATES[set.template];
    const lesson = await call('POST', createPath, { template: set.template, title: set.data.title });
    try {
      const activities = [...lesson.activities].sort((a, b) => a.position - b.position);
      if (activities.length !== questions.length || activities.some((a, i) => a.type !== questions[i].type)) {
        throw new Error('Mẫu đề trên máy chủ khác bảng trong script (số câu hoặc loại câu).');
      }
      for (const [i, node] of activities.entries()) {
        const path = `${course}/activities/${node.id}`;
        const activity = await call('GET', path);
        const question = questions[i];
        const guide = question.type === 'WRITING' ? activity.content.aiGuide : activity.content;
        if (question.type !== 'SPEAKING' && (guide?.rubric !== question.rubric || guide?.taskType !== question.taskType)) {
          throw new Error(`Câu ${i + 1}: dạng đề trên máy chủ khác bảng trong script.`);
        }
        await call('PUT', path, {
          type: activity.type, title: activity.title, points: activity.points, section: activity.section,
          content: fill(activity.content, question, set.data.questions[i]), hintEnabled: activity.hintEnabled,
        });
      }
      const gaps = await call('GET', `${course}/lessons/${lesson.id}/practice-gaps`);
      log(`${set.name}: đã tạo bản nháp "${set.data.title}" (${activities.length} câu, bài ${lesson.id}).`);
      for (const gap of gaps) {
        const i = activities.findIndex((a) => a.id === gap.activityId);
        const what = gap.missing === 'IMAGE' ? `thiếu hình. ${set.data.questions[i]?.imageBrief ?? ''}` : `còn thiếu ${gap.missing}`;
        log(`  ${activities[i]?.title ?? gap.activityId}: ${what}`);
      }
      created += 1;
    } catch (error) {
      throw new Error(`${set.name}: điền dở dang, hãy xoá bài ${lesson.id} trong Studio rồi chạy lại. ${error.message}`);
    }
  }
  log(`\nXong: tạo ${created}, bỏ qua ${skipped}. Chưa xuất bản gì.`);
  return { created, skipped };
}

// ── Dòng lệnh ────────────────────────────────────────────────────────────────

const USAGE = `Cách dùng:
  node scripts/de-mau.mjs check
  node scripts/de-mau.mjs apply --base https://<slug>.<tên-miền> --course <id> --module <id> --cookie-file <file> [--only TEMPLATE-n] [--dry-run]`;

async function main(argv) {
  const [command, ...rest] = argv;
  if (command === 'check' && !rest.length) {
    const { errors, sets } = check();
    if (errors.length) {
      console.error(errors.join('\n'));
      console.error(`\nKHÔNG ĐẠT: ${errors.length} lỗi.`);
      return 1;
    }
    console.log(`ĐẠT: ${sets.length} đề, ${sets.reduce((sum, set) => sum + set.data.questions.length, 0)} câu.`);
    return 0;
  }
  if (command === 'apply') {
    const string = { type: 'string' };
    const { values } = parseArgs({ args: rest, options: { base: string, course: string, module: string, 'cookie-file': string, only: string, 'dry-run': { type: 'boolean' } } });
    await apply(values);
    return 0;
  }
  console.error(USAGE);
  return 2;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main(process.argv.slice(2)).then((code) => {
    process.exitCode = code;
  }, (error) => {
    console.error(error.message);
    console.error(USAGE);
    process.exitCode = 1;
  });
}
