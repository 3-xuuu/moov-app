/** Dữ liệu giới thiệu khoá, chuẩn hoá từ hai nguồn (CourseState của học sinh, landing công khai) cho `CourseIntro`. Mọi con số là số TÍNH từ cây khoá. */
export type IntroItem = { title: string; body: string };

export type IntroLesson = {
  id: string;
  title: string;
  /** Bài đã học xong: chỉ có ở chế độ learner. */
  done?: boolean;
};

export type IntroStage = {
  id: string;
  /** Tên chặng đã bỏ tiền tố "Chặng N:". */
  title: string;
  theme: string | null;
  outcome: string | null;
  lessons: IntroLesson[];
};

export type CourseIntroData = {
  title: string;
  description: string | null;
  ageMin: number | null;
  ageMax: number | null;
  badges: IntroItem[];
  stages: IntroStage[];
  lessonsTotal: number;
  /** Tên các dự án bé tự làm (bài thường có bài tập dự án). */
  projects: string[];
  skills: IntroItem[];
  certificate: IntroItem[];
  parentTools: IntroItem[];
  hasCertificate: boolean;
  languages: string[];
  language: string | null;
};

export type IntroMode = 'public' | 'learner';
