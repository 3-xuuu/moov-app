/**
 * Nội dung trang giới thiệu khoá cho phụ huynh (`/parents/future-education-group/courses/<khoá>`).
 *
 * Chỉ viết những gì Moov App đã có thật (lộ trình, thi, chứng chỉ, báo cáo cho phụ huynh: nguồn ở `docs/MOOV_APP_NHOM_11_BAN_KHOA_LAP_TRINH.md`
 * và dữ liệu 3 khoá ở `output/moov-app-3-khoa-2026-12-12`). Điều chưa có thông tin (giáo viên, ảnh, cảm nhận, liên hệ) do trung tâm nhập ở Studio
 * (`LandingEditorScreen`); chưa nhập thì trang ẩn mục đó, không tự bịa.
 */

/** Slug của trung tâm bán lẻ của Moov: trang khoá học chỉ có ở trung tâm này. */
export const COURSE_CENTER_SLUG = 'future-education-group';


export type Chapter = { name: string; /** Một câu "sau chặng này con làm được gì"; rỗng thì không hiện (khoá tự dựng chưa có lời của trung tâm). */ result: string; projects: readonly string[] };

export type CourseContent = {
  key: string;
  /** Id khoá ở trung tâm (prod): để tìm sản phẩm đang bán và học phí thật. Dev có id khác thì học phí hiện "Liên hệ trung tâm". */
  courseId: string;
  name: string;
  /** Hành tinh minh hoạ ở `/site/<planet>.webp` (cho tới khi có ảnh thật của trung tâm). */
  planet: string;
  ageMin: number;
  ageMax: number;
  ageLabel: string;
  tool: string;
  device: string;
  /** Một câu lợi ích chính cho con (hero). */
  benefit: string;
  shortPitch: string;
  worries: readonly { title: string; body: string }[];
  chapters: readonly Chapter[];
  experiences: readonly { title: string; body: string }[];
  outcomes: { knowledge: readonly string[]; skills: readonly string[]; attitude: readonly string[] };
  needs: string;
  extraFaq: { q: string; a: string };
  /** Khoá có bài thi chứng chỉ, dự án tốt nghiệp: quyết định có hiện mục Chứng chỉ không. */
  hasCertificate: boolean;
  hasCapstone: boolean;
};

const SHARED_WORRIES = {
  noCode: {
    title: 'Ba mẹ không biết lập trình, có kèm con được không?',
    body: 'Được. Mỗi bài có phần "Ghi chú cho phụ huynh": con đang luyện gì và ba mẹ nên hỏi con câu nào, để đồng hành mà không phải làm thay con.',
  },
  progress: {
    title: 'Con học thật hay chỉ chơi?',
    body: 'Mỗi dự án được chấm tự động theo tiêu chí công khai ngay trong bài. Học xong con còn có bài thi chứng chỉ và một dự án tốt nghiệp do giáo viên chấm.',
  },
  safe: {
    title: 'Ba mẹ lo con dùng máy quá nhiều, hoặc lộ thông tin?',
    body: 'Ba mẹ có chế độ phụ huynh riêng, mở bằng mã PIN, để xem con học gì và đặt giờ ngừng học. Sản phẩm của con không được chứa số điện thoại, email hay đường link.',
  },
} as const;

const COMMON_EXPERIENCE = [
  { title: '20 sản phẩm do chính con làm ra', body: 'Mỗi bài kết thúc bằng một dự án chạy được. Con có thứ để khoe, thay vì chỉ làm bài tập.' },
  { title: 'Thử thách cuối mỗi chặng', body: 'Sau 5 dự án là một bài thử thách ngắn. Làm lại thoải mái, đáp án nào cũng có giải thích.' },
  { title: 'Hai bài thi thử và một bài thi chứng chỉ', body: 'Con làm quen cách thi trước, rồi mới thi thật. Bài thi chứng chỉ có cả phần lý thuyết và phần thực hành ngay trong phòng thi.' },
  { title: 'Dự án tốt nghiệp của riêng con', body: 'Con tự chọn đề tài. Giáo viên chấm theo bốn tiêu chí: ý tưởng, kỹ thuật, sáng tạo, trình bày, và nhận xét lại cho con.' },
] as const;

export const COURSES: readonly CourseContent[] = [
  {
    key: 'scratch-3',
    courseId: '1a39ac7e-b31d-466b-a027-c25d0c88791d',
    name: 'Lập trình Scratch 3.0: tự làm game và phim hoạt hình',
    planet: 'planet-robot',
    ageMin: 8,
    ageMax: 12,
    ageLabel: '8 đến 12 tuổi',
    tool: 'Sân khấu Khối của Moov (kéo thả khối lệnh, giống Scratch 3.0)',
    device: 'Máy tính có bàn phím và chuột, chạy ngay trên trình duyệt, không cần cài đặt',
    benefit: 'Con tự tay làm ra game và phim hoạt hình của mình, và hiểu vì sao nó chạy được.',
    shortPitch: 'Con kéo thả khối lệnh để làm 20 sản phẩm chơi được, từ tên biết nhảy múa đến game bắn thiên thạch.',
    worries: [
      { title: 'Con mê game, ba mẹ muốn con làm ra game', body: 'Con không chỉ chơi. Con tự làm game đua xe, bóng bàn, chú chim vượt ống, và hiểu cách một trò chơi được tạo ra.' },
      SHARED_WORRIES.noCode,
      SHARED_WORRIES.progress,
      SHARED_WORRIES.safe,
    ],
    chapters: [
      {
        name: 'Tọa độ và hiệu ứng',
        result: 'Con điều khiển nhân vật di chuyển, đổi hình, phát âm thanh trên sân khấu.',
        projects: ['Tên em biết nhảy múa', 'Thủy cung kỳ thú', 'Trình diễn thời trang Vector', 'Dàn nhạc điện tử', 'Thám hiểm hệ Mặt Trời'],
      },
      {
        name: 'Sự kiện và tương tác',
        result: 'Con làm cho sản phẩm phản ứng khi người chơi bấm phím, chạm chuột hay nói chuyện.',
        projects: ['Cánh đồng bướm bay', 'Mê cung thoát hiểm', 'Phim hoạt hình song ngữ Việt – Anh', 'Bút vẽ ma thuật', 'Trợ lý ảo hỏi đáp'],
      },
      {
        name: 'Biến số và điều kiện',
        result: 'Con biết đếm điểm, đặt luật thắng thua và cho chương trình tự chọn việc cần làm.',
        projects: ['Robot săn sao', 'Hứng trái cây', 'Bóng bàn Pong 2 người chơi', 'Cá lớn nuốt cá bé', 'Đố vui Toán học'],
      },
      {
        name: 'Bản sao và game nâng cao',
        result: 'Con tạo nhiều đối tượng cùng lúc và hoàn thiện những game đầy đủ màn chơi.',
        projects: ['Bắn thiên thạch vũ trụ', 'Chú chim vượt ống', 'Đua xe vượt chướng ngại vật', 'Ninja né bóng bằng bàn phím', 'Chiến dịch bảo vệ đại dương'],
      },
    ],
    experiences: COMMON_EXPERIENCE,
    outcomes: {
      knowledge: [
        'Hiểu tọa độ x, y trên sân khấu và cách đặt một nhân vật vào đúng chỗ',
        'Phân biệt được sự kiện, vòng lặp, điều kiện và biến số',
        'Biết bản sao (clone) dùng để làm gì trong game',
      ],
      skills: [
        'Tự làm được 20 dự án chạy được, từ hoạt hình đến game nhiều màn',
        'Tìm và sửa lỗi khi chương trình chạy sai ý',
        'Chia một ý tưởng lớn thành các bước nhỏ rồi ghép lại',
        'Làm xong bài thi chứng chỉ gồm lý thuyết và một dự án thực hành',
      ],
      attitude: [
        'Dám thử, sai thì sửa thay vì bỏ cuộc',
        'Tự hào kể và cho người thân chơi sản phẩm của mình',
        'Hoàn thành một dự án tốt nghiệp theo đề tài con tự chọn',
      ],
    },
    needs: 'Con biết đọc và gõ chữ, có máy tính để học. Con chưa biết lập trình vẫn học được từ bài đầu tiên.',
    hasCertificate: true,
    hasCapstone: true,
    extraFaq: { q: 'Con học Scratch 3.0 trên máy nào?', a: 'Trên máy tính có bàn phím và chuột, mở bằng trình duyệt, không cần cài phần mềm. Điện thoại chỉ dùng để xem sản phẩm của con.' },
  },
  {
    key: 'scratch-jr',
    courseId: '1fdd60f2-1d1b-4ba9-b66e-f030eafaceb9',
    name: 'Lập trình đầu đời cho bé (Scratch Jr)',
    planet: 'planet-sky',
    ageMin: 5,
    ageMax: 8,
    ageLabel: '5 đến 8 tuổi',
    tool: 'Sân khấu Bé của Moov (kéo thả khối hình nhiều màu, giống Scratch Jr)',
    device: 'Máy tính bảng hoặc máy tính. Điện thoại chỉ xem được sản phẩm của bé',
    benefit: 'Bé làm cho nhân vật chạy, nhảy, nói và kể chuyện, ngay cả khi chưa đọc thạo.',
    shortPitch: 'Bé kéo thả các khối hình nhiều màu để làm 20 câu chuyện và trò chơi nhỏ, có đọc to hướng dẫn.',
    worries: [
      { title: 'Bé chưa đọc thạo, có học được không?', body: 'Được. Hướng dẫn và câu hỏi viết bằng câu ngắn, từ đơn giản và có đọc to. Ba mẹ có thể ngồi cùng bé.' },
      { title: 'Ba mẹ muốn bé học qua chơi nhưng không lãng phí giờ máy', body: 'Mỗi bài là một câu chuyện hay trò chơi bé tự làm: xe buýt đến trường, đua thú rừng xanh, thiệp sinh nhật tặng mẹ.' },
      SHARED_WORRIES.noCode,
      SHARED_WORRIES.safe,
    ],
    chapters: [
      {
        name: 'Sân khấu và chuyển động',
        result: 'Bé cho nhân vật đi, quay, nhảy theo đúng thứ tự các bước bé sắp xếp.',
        projects: ['Chuyến xe buýt đến trường', 'Đại hội đua thú rừng xanh', 'Phi hành gia khám phá mặt trăng', 'Vũ điệu dưới đáy đại dương', 'Đèn giao thông thông minh'],
      },
      {
        name: 'Hoạt ảnh và âm thanh',
        result: 'Bé thêm tiếng động, lời nói và hiệu ứng để nhân vật sống động hơn.',
        projects: ['Ban nhạc thú cưng', 'Trò chơi trốn tìm', 'Phép thuật biến hình', 'Thiệp chúc mừng sinh nhật mẹ', 'Mê cung tìm kho báu'],
      },
      {
        name: 'Kể chuyện nhiều cảnh',
        result: 'Bé nối nhiều cảnh thành một câu chuyện có đầu có cuối.',
        projects: ['Vòng tuần hoàn Ngày và Đêm', 'Bốn mùa trong năm', 'Cuộc hội thoại thông minh', 'Trò chơi hứng táo', 'Đội bóng đá mini'],
      },
      {
        name: 'Tư duy logic và vòng lặp',
        result: 'Bé dùng vòng lặp, sự kiện và nhiều nhân vật phối hợp để làm trò chơi trọn vẹn.',
        projects: ['Đồng hồ báo thức', 'Tàu lượn siêu tốc', 'Bảo vệ khu rừng', 'Rạp xiếc vui nhộn', 'Câu chuyện cổ tích của em'],
      },
    ],
    experiences: COMMON_EXPERIENCE,
    outcomes: {
      knowledge: [
        'Biết sắp xếp các bước theo đúng thứ tự để nhân vật làm việc',
        'Biết dùng vòng lặp để lặp một việc nhiều lần',
        'Biết bắt đầu chương trình bằng một sự kiện: bấm cờ, chạm, va chạm',
      ],
      skills: [
        'Tự làm được 20 dự án nhỏ, từ câu chuyện đến trò chơi',
        'Phối hợp nhiều nhân vật trong cùng một cảnh',
        'Tự tìm và sửa lỗi khi nhân vật làm sai việc',
        'Làm bài thi chứng chỉ gồm lý thuyết và một dự án thực hành',
      ],
      attitude: [
        'Thích kể chuyện và sáng tạo bằng máy tính',
        'Kiên nhẫn thử lại khi chưa ra đúng ý',
        'Tự tin khoe sản phẩm của mình với cả nhà',
      ],
    },
    needs: 'Máy tính bảng hoặc máy tính. Bé chưa cần biết đọc thạo, ba mẹ có thể ngồi cùng bé ở những bài đầu.',
    hasCertificate: true,
    hasCapstone: true,
    extraFaq: { q: 'Bé chưa biết đọc thì học thế nào?', a: 'Hướng dẫn và câu hỏi đều có đọc to, câu chữ ngắn. Ba mẹ có thể ngồi cùng bé, đọc câu hỏi và để bé tự chọn.' },
  },
  {
    key: 'app-inventor',
    courseId: '8db60e79-5408-453f-ac56-d7252e01d3f0',
    name: 'Lập trình App Inventor: tự làm app chạy trên điện thoại',
    planet: 'planet-space',
    ageMin: 11,
    ageMax: 15,
    ageLabel: '11 đến 15 tuổi',
    tool: 'Xưởng App của Moov (kéo thả khối lệnh, làm việc giống MIT App Inventor)',
    device: 'Máy tính để làm app. Điện thoại hoặc máy tính bảng để cài và thử app',
    benefit: 'Con làm ra app thật, cài lên chính điện thoại của mình và cho cả nhà dùng thử.',
    shortPitch: 'Con thiết kế, ghép khối lệnh và chạy thử 20 app: danh thiếp số, la bàn, máy tính, game, sổ tay việc cần làm.',
    worries: [
      { title: 'Con dùng điện thoại suốt ngày, ba mẹ muốn con làm ra thứ gì đó', body: 'Con chuyển từ người dùng thành người làm ra app. Sản phẩm cài được lên màn hình chính điện thoại, bằng link hoặc mã QR.' },
      SHARED_WORRIES.noCode,
      SHARED_WORRIES.progress,
      {
        title: 'Ba mẹ lo app của con xin quyền riêng tư',
        body: 'Cảm biến điện thoại (la bàn, đếm bước, vị trí, quét mã, giọng nói) chỉ bật khi ba mẹ bật trong phần dành cho phụ huynh. App của con không được chứa số điện thoại, email hay đường link.',
      },
    ],
    chapters: [
      {
        name: 'Giao diện và đa phương tiện',
        result: 'Con dựng được màn hình app với nút, nhãn, ảnh, âm thanh và cho chúng phản ứng khi bấm.',
        projects: ['Danh thiếp số cá nhân', 'Máy đếm nhảy dây và cài app', 'HelloCodi: chú chó biết chào', 'Máy phát nhạc và đàn đọc nốt', 'Bảng vẽ thông minh'],
      },
      {
        name: 'Danh sách và cảm biến',
        result: 'Con dùng danh sách dữ liệu và cảm biến của điện thoại để app thông minh hơn.',
        projects: ['Quả cầu tiên tri', 'Xúc xắc may mắn', 'Trợ lý phiên dịch giọng nói', 'La bàn và đếm bước', 'Máy tính bỏ túi'],
      },
      {
        name: 'Game di động và thủ tục',
        result: 'Con làm game cảm ứng, dùng thủ tục để gom việc lặp lại cho gọn.',
        projects: ['Game Đập chuột', 'Game Bóng nảy phá gạch', 'Mê cung nghiêng máy', 'Game Bắt khỉ', 'Đồng hồ bấm giờ'],
      },
      {
        name: 'Nhiều màn hình và dữ liệu',
        result: 'Con làm app nhiều màn hình, biết lưu dữ liệu và hoàn thiện app dùng được hằng ngày.',
        projects: ['App trắc nghiệm có kỷ lục', 'Sổ tay việc cần làm', 'App tính BMI cho cả nhà', 'Săn kho báu bằng mã QR', 'Cẩm nang du lịch nhiều màn hình'],
      },
    ],
    experiences: [
      ...COMMON_EXPERIENCE.slice(0, 1),
      { title: 'Cài app của con lên điện thoại', body: 'App chạy trên màn hình chính điện thoại bằng link hoặc mã QR, không cần file cài đặt. Ba mẹ xác nhận bằng mã PIN trước khi chia sẻ cho người có link.' },
      ...COMMON_EXPERIENCE.slice(1),
    ],
    outcomes: {
      knowledge: [
        'Hiểu app gồm giao diện (thiết kế) và hành vi (khối lệnh) và hai phần ghép với nhau ra sao',
        'Phân biệt được sự kiện, biến, danh sách và thủ tục',
        'Biết cảm biến điện thoại cho app những thông tin gì',
      ],
      skills: [
        'Tự làm được 20 app, từ danh thiếp số đến app nhiều màn hình',
        'Thử app trên máy tính và trên điện thoại, tìm và sửa lỗi',
        'Làm bài thi chứng chỉ gồm lý thuyết và một app nhỏ làm trong Xưởng App',
      ],
      attitude: [
        'Nhìn một ứng dụng quen thuộc và tự hỏi "mình có làm được không"',
        'Chịu khó sửa app từng chút cho tới khi chạy đúng ý',
        'Hoàn thành một app tốt nghiệp theo đề tài con tự chọn và trình bày với giáo viên',
      ],
    },
    needs: 'Máy tính để làm app. Điện thoại hoặc máy tính bảng để thử app. Một số bài dùng cảm biến, khi chưa bật cảm biến con vẫn làm và thử bài bằng bảng giả lập.',
    hasCertificate: true,
    hasCapstone: true,
    extraFaq: { q: 'App của con chạy trên iPhone hay Android?', a: 'Con cài app lên màn hình chính bằng link hoặc mã QR, chạy trên trình duyệt điện thoại. Cách cài hơi khác nhau giữa iPhone và Android, trong bài có hướng dẫn từng bước.' },
  },
];

/** Nội dung viết tay của 3 khoá Future Education (theo `key` hoặc id khoá). Khoá khác: `genericCourse` tự dựng từ dữ liệu khoá. */
export const courseByKeyOrId = (value: string) => COURSES.find((course) => course.key === value || course.courseId === value) ?? null;

/** Cách cấp chứng chỉ, giống nhau ở cả ba khoá. Điều kiện đọc từ luật đã cấu hình ở Moov App (thi chứng chỉ đạt từ 70 điểm, dự án tốt nghiệp được duyệt). */
export const CERTIFICATE = {
  conditions: [
    'Xong ít nhất 16 trong 20 dự án và đã làm ít nhất một bài thi thử',
    'Đạt từ 70 điểm ở bài thi chứng chỉ (lý thuyết và thực hành)',
    'Dự án tốt nghiệp được giáo viên duyệt',
  ],
  value: [
    'Có mã xác thực và mã QR. Ai quét cũng kiểm tra được chứng chỉ là thật, nhưng không thấy tuổi, trường hay ảnh của con',
    'Ba mẹ nhập tên con và tải bản PDF để in',
  ],
} as const;

export const PARENT_BENEFITS = [
  { title: 'Báo cáo tiến độ qua email', body: 'Khi con xong một chặng, nộp thử thách hay làm bài thi, ba mẹ nhận email tóm tắt kèm gợi ý "10 phút làm cùng con". Ba mẹ tự bật, tự tắt.' },
  { title: 'Xem con đang học gì bất cứ lúc nào', body: 'Chế độ phụ huynh mở bằng mã PIN: xem tổng quan học tập của con, đặt giờ ngừng học và giới hạn thời gian.' },
  { title: 'Chơi thử sản phẩm của con', body: 'Khi con xong chặng, ba mẹ nhận link chạy thử sản phẩm của con ngay trong email, không cần tài khoản.' },
  { title: 'Sản phẩm và chứng chỉ của con', body: 'Dự án tốt nghiệp, chứng chỉ có mã QR và bản PDF, là thứ ba mẹ giữ lại sau khoá học.' },
] as const;

type LandingInput = {
  id: string;
  title: string;
  description?: string | null;
  ageMin?: number | null;
  ageMax?: number | null;
  lessons: number;
  hasCertificate: boolean;
  hasCapstone: boolean;
  chapters: { title: string; lessons: string[] }[];
};

/**
 * Khoá không có bản viết tay: dựng trang từ chính dữ liệu khoá (tên, tuổi, chặng và tên bài) cộng phần chung của Moov (nỗi lo của phụ huynh,
 * quyền lợi, FAQ) mà ai cũng đúng. KHÔNG bịa lợi ích riêng của khoá: câu lợi ích lấy từ mô tả của khoá, mục nào không có dữ liệu thì để trống để trang ẩn.
 */
export function genericCourse(landing: LandingInput): CourseContent {
  const chapters: Chapter[] = landing.chapters.map((chapter) => ({
    name: chapter.title.replace(/^\s*(Chặng|Stage)\s*\d+\s*[:·-]\s*/i, ''),
    result: '',
    projects: chapter.lessons,
  }));
  const ageLabel = landing.ageMin && landing.ageMax ? `${landing.ageMin} đến ${landing.ageMax} tuổi` : landing.ageMin ? `từ ${landing.ageMin} tuổi` : '';
  const firstSentence = (landing.description ?? '').trim().split(/(?<=[.!?])\s/)[0] ?? '';
  return {
    key: landing.id,
    courseId: landing.id,
    name: landing.title,
    planet: 'planet-robot',
    ageMin: landing.ageMin ?? 0,
    ageMax: landing.ageMax ?? 0,
    ageLabel,
    tool: 'Moov App',
    device: 'Thiết bị có trình duyệt web',
    benefit: firstSentence.length > 0 && firstSentence.length <= 200 ? firstSentence : `Con học ${landing.title} qua ${landing.lessons} bài học có dự án để tự làm.`,
    shortPitch: `${landing.lessons} bài học, chia ${chapters.length} chặng.`,
    worries: [SHARED_WORRIES.noCode, SHARED_WORRIES.progress, SHARED_WORRIES.safe],
    chapters,
    experiences: [
      { title: `${landing.lessons} bài học, bài nào cũng có việc để làm`, body: 'Mỗi bài có hướng dẫn từng bước và phần luyện tập, con làm xong là thấy kết quả ngay.' },
      ...(landing.hasCertificate ? [COMMON_EXPERIENCE[2]] : []),
      ...(landing.hasCapstone ? [COMMON_EXPERIENCE[3]] : []),
    ],
    outcomes: {
      knowledge: chapters.slice(0, 4).map((chapter) => `Nắm được chủ đề: ${chapter.name}`),
      skills: [`Tự hoàn thành ${landing.lessons} bài học của khoá`, ...(landing.hasCertificate ? ['Làm bài thi chứng chỉ cuối khoá'] : [])],
      attitude: ['Tự tin học theo nhịp của riêng mình', 'Có sản phẩm và kết quả để khoe với cả nhà'],
    },
    needs: 'Con chưa có nền tảng vẫn học được từ bài đầu tiên.',
    extraFaq: { q: 'Con cần thiết bị gì để học?', a: 'Một thiết bị có trình duyệt web. Một số bài hợp máy tính hơn điện thoại, bài học sẽ nói rõ.' },
    hasCertificate: landing.hasCertificate,
    hasCapstone: landing.hasCapstone,
  };
}
