// Chạy: node --test scripts/de-mau.test.mjs (không gọi mạng).
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { cpSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { apply, check, DATA_DIR, fill, parseCookie, PLACEHOLDER, skeleton, TEMPLATES } from './de-mau.mjs';

const script = fileURLToPath(new URL('./de-mau.mjs', import.meta.url));
const java = readFileSync(new URL('../api/src/main/java/com/moovpark/moovapp/content/internal/PracticeTemplates.java', import.meta.url), 'utf8');
const data = (name) => JSON.parse(readFileSync(join(DATA_DIR, `${name}.json`), 'utf8'));
const text = (markdown) => ({ type: 'TEXT', markdown });
const filledContent = (name, i) => {
  const set = data(name);
  const question = TEMPLATES[set.template][i];
  return fill(skeleton(question), question, set.questions[i]);
};

test('all twenty six sample files pass the check', () => {
  const { errors, sets } = check();
  assert.deepEqual(errors, []);
  assert.equal(sets.length, 26);
});

test('the check reports placeholders, digits in read aloud sentences and a missing picture description', () => {
  const dir = mkdtempSync(join(tmpdir(), 'de-mau-'));
  try {
    cpSync(DATA_DIR, dir, { recursive: true });
    const broken = (name, change) => {
      const set = data(name);
      change(set);
      writeFileSync(join(dir, `${name}.json`), JSON.stringify(set));
    };
    broken('TOEIC_SPEAKING-1', (set) => {
      set.questions[0].sentences[0] = 'Please come to room 2 before the meeting starts so that we can begin on time.';
      set.questions[9].info = 'Another table';
    });
    broken('KET_WRITING-1', (set) => {
      set.questions[0].task = PLACEHOLDER;
      delete set.questions[1].visualFacts;
    });
    const errors = check(dir).errors.join('\n');
    for (const expected of ['có chữ số', 'dùng chung một bảng', '[Chưa soạn', 'thiếu "visualFacts"']) assert.ok(errors.includes(expected), expected);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

test('the structure table still matches PracticeTemplates.java', () => {
  const keys = [...java.matchAll(/(?:cambridge|ielts|speaking|new Template)\("([A-Z_]+)"/g)].map((m) => m[1]);
  assert.deepEqual(Object.keys(TEMPLATES).sort(), keys.sort());
  assert.ok(java.includes(`"${PLACEHOLDER}"`));
  for (const questions of Object.values(TEMPLATES)) {
    for (const question of questions) assert.ok(java.includes(`"${question.lead}"`), question.lead);
  }
});

test('a writing question becomes the service content with the task, the required points and the picture description', () => {
  assert.deepEqual(filledContent('KET_WRITING-1', 0), {
    prompt: [text('Read the message below and write your reply. Write 25 words or more.'), text(data('KET_WRITING-1').questions[0].task)],
    aiGuide: { rubric: 'CAMBRIDGE_A2_KEY', taskType: 'EMAIL', contentPoints: ['Says what time they can come', 'Says where to meet', 'Says what Alex needs to bring'] },
  });
  assert.deepEqual(filledContent('MOVERS_WRITING-1', 0), {
    prompt: [text('Look at the picture. Finish the sentence.'), text('The girl is flying a ______.')],
    aiGuide: { rubric: 'CAMBRIDGE_A1_MOVERS', taskType: 'MOVERS_COMPLETE_SENTENCE', visualFacts: data('MOVERS_WRITING-1').questions[0].visualFacts },
  });
});

test('talk and read aloud questions become the service content', () => {
  assert.deepEqual(filledContent('IELTS_SPEAKING-1', 4), {
    rubric: 'IELTS_ACADEMIC', taskType: 'IELTS_PART_2',
    prompt: [text('Talk about the topic on the card. You have one minute to prepare and up to two minutes to speak. Use the points to help you.'),
      text('Describe a practical skill that you learned outside school.')],
    prepSeconds: 60, talkSeconds: 120,
    cues: ['what the skill is', 'who helped you to learn it', 'how you practised it', 'and explain why this skill is useful to you'],
  });
  assert.deepEqual(filledContent('TOEIC_SPEAKING-1', 7), {
    rubric: 'TOEIC_SW', taskType: 'TOEIC_S_RESPOND_WITH_INFO',
    prompt: [text('Use the information below to answer the question.'), text(data('TOEIC_SPEAKING-1').questions[7].task)],
    prepSeconds: 45, talkSeconds: 15,
    info: [text(data('TOEIC_SPEAKING-1').questions[7].info)],
  });
  assert.deepEqual(filledContent('TOEIC_SPEAKING-1', 2), {
    rubric: 'TOEIC_SW', taskType: 'TOEIC_S_DESCRIBE_PICTURE',
    prompt: [text('Describe the picture in as much detail as you can.'), text('Talk about the place, the people, and what they are doing.')],
    prepSeconds: 45, talkSeconds: 30,
    visualFacts: data('TOEIC_SPEAKING-1').questions[2].visualFacts,
  });
  assert.deepEqual(filledContent('TOEIC_SPEAKING-1', 0), {
    prompt: [text('Read each sentence aloud. Speak clearly and at a natural speed.')],
    sentences: data('TOEIC_SPEAKING-1').questions[0].sentences.map((sentence, i) => ({ id: `s${i + 1}`, text: sentence })),
  });
});

test('filling never overwrites text that is no longer a placeholder', () => {
  const question = TEMPLATES.PET_WRITING[0];
  const edited = skeleton(question);
  edited.prompt[1].markdown = 'Teacher text';
  assert.throws(() => fill(edited, question, data('PET_WRITING-1').questions[0]), /không còn trống/);
});

test('the cookie file may be a curl cookie jar, a cookie string or a bare token', () => {
  assert.equal(parseCookie('# Netscape\n#HttpOnly_.example.test\tTRUE\t/\tTRUE\t0\tmoov_at\taaa.bbb.ccc\n'), 'aaa.bbb.ccc');
  assert.equal(parseCookie('Cookie: moov_rt=zzz; moov_at=aaa.bbb.ccc'), 'aaa.bbb.ccc');
  assert.equal(parseCookie('aaa.bbb.ccc\n'), 'aaa.bbb.ccc');
  assert.throws(() => parseCookie('moov_rt=zzz'), /moov_at/);
});

const COURSE = '11111111-1111-4111-8111-111111111111';
const MODULE = '22222222-2222-4222-8222-222222222222';
const options = (extra) => ({ base: 'https://demo.example.test', course: COURSE, module: MODULE, ...extra });

test('apply creates a draft, updates every activity, never publishes and never prints the cookie', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'de-mau-'));
  const cookieFile = join(dir, 'cookie');
  writeFileSync(cookieFile, 'moov_at=secret.token.value');
  const questions = TEMPLATES.KET_WRITING;
  const nodes = questions.map((q, i) => ({ id: `a${i}`, type: q.type, title: `Q${i + 1}`, position: i, points: 0, section: null, hintEnabled: false }));
  const calls = [];
  const logs = [];
  const lessons = [];
  const fetchImpl = async (url, init) => {
    const path = url.replace('https://demo.example.test/api/admin/courses/' + COURSE, '');
    calls.push({ method: init.method, path, init });
    const json = (body) => new Response(JSON.stringify(body));
    if (init.method === 'GET' && path === '') return json({ modules: [{ id: MODULE, lessons }] });
    if (init.method === 'POST') return json({ id: 'lesson-1', activities: nodes });
    if (path.endsWith('/practice-gaps')) return json([{ activityId: 'a1', position: 1, missing: 'IMAGE' }]);
    const i = nodes.findIndex((n) => path === `/activities/${n.id}`);
    return init.method === 'GET' ? json({ ...nodes[i], content: skeleton(questions[i]) }) : json({});
  };
  try {
    const run = () => apply(options({ 'cookie-file': cookieFile, only: 'KET_WRITING-1' }), { fetchImpl, log: (line) => logs.push(line) });
    assert.deepEqual(await run(), { created: 1, skipped: 0 });
    assert.deepEqual(calls.map((c) => `${c.method} ${c.path}`), [
      'GET ', `POST /modules/${MODULE}/lessons/from-practice-template`,
      'GET /activities/a0', 'PUT /activities/a0', 'GET /activities/a1', 'PUT /activities/a1',
      'GET /lessons/lesson-1/practice-gaps',
    ]);
    assert.ok(calls.every((c) => c.init.headers.Origin === 'https://demo.example.test' && c.init.redirect === 'manual'));
    assert.deepEqual(JSON.parse(calls[5].init.body).content, filledContent('KET_WRITING-1', 1));
    assert.ok(logs.some((line) => line.includes('Q2: thiếu hình')));
    assert.ok(!logs.join('\n').includes('secret'));

    lessons.push({ title: data('KET_WRITING-1').title });
    calls.length = 0;
    assert.deepEqual(await run(), { created: 0, skipped: 1 });
    assert.equal(calls.length, 1);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

test('a dry run makes no request and does not read the cookie file', async () => {
  const logs = [];
  await apply(options({ 'cookie-file': '/does/not/exist', 'dry-run': true }), { fetchImpl: () => assert.fail('no request'), log: (line) => logs.push(line) });
  assert.ok(logs.join('\n').includes('TOEIC_SPEAKING-2'));
});

test('apply refuses missing parameters, plain http and bad ids', async () => {
  await assert.rejects(apply({}), /Thiếu tham số: --base, --course, --module, --cookie-file/);
  await assert.rejects(apply(options({ 'cookie-file': 'x', base: 'http://demo.example.test' })), /https/);
  await assert.rejects(apply(options({ 'cookie-file': 'x', course: '../x' })), /UUID/);
  const run = spawnSync(process.execPath, [script, 'apply'], { encoding: 'utf8' });
  assert.equal(run.status, 1);
  assert.match(run.stderr, /Thiếu tham số/);
});
