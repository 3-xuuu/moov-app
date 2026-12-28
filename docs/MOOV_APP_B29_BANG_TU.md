# B29, lát L0: bảng từ và quy tắc dịch zh, fr, es, id

Người dịch mỗi tiếng chỉ cần file này cùng `web/messages/en.json` và `vi.json`. Plan: `MOOV_APP_B29_NGON_NGU_PLAN.md`.

## 0. Nguyên tắc chung

- Dịch từ bản Anh. Câu Anh mơ hồ thì xem bản Việt cùng khoá. Không dịch từng chữ, viết như một app học tập thật ở nước đó.
- zh là giản thể đại lục. fr là tiếng Pháp ở Pháp. es là tiếng Tây Ban Nha trung tính (đọc ổn ở cả Tây Ban Nha và Mỹ Latinh). id là tiếng Indonesia chuẩn, thân thiện.
- Một khái niệm dùng một từ. Theo đúng bảng ở mục 3.
- Câu nào nhắc tên một nút, mục, tab (ví dụ `errors.CERT_PROJECT_MISSING` nhắc ô "Passing the exam is enough") thì dùng đúng bản dịch của nhãn đó.
- **Không dịch** (không đưa vào file tiếng mới, app tự lấy bản Anh): `moovAdmin.*`, `site.legal.*`.
- **Giữ tiếng Anh** (là nội dung khoá tiếng Anh, bản Việt cũng để tiếng Anh): `site.worlds.{sky,jungle,ocean,ice,castle}.s1`, `s2`, `s3`, `s1l`, `s2l`, `s3l`. Của `pyramid`, `space`, `robot` thì dịch.

## 1. Xưng hô theo người đọc

| | zh | fr | es | id |
|---|---|---|---|---|
| Thân mật (học sinh) | 你 | tu | tú (không dùng vos, vosotros) | kamu, -mu |
| Lịch sự (phụ huynh, trung tâm) | 您 | vous | usted | Anda (luôn viết hoa A) |

Số nhiều trong es: `ustedes` hoặc viết lại câu. Khi em tự nói về mình (nút, câu em gửi bố mẹ) thì ngôi thứ nhất: 我, je, yo, aku.

### 1.1. Thân mật

- `student.*`, **trừ** phần phụ huynh ở 1.2.
- `student.parent.signedOut` (em bấm vào khi chưa đăng nhập).
- `student.family`: `pickTitle`, `pickLead`, `pinLabel`, `pinSubmit`, `pinNotSet`, `switchTitle`, `switchButton`, `cancel` (màn chọn hồ sơ của em).
- `student.ai.noCredit.shareText`: em viết cho bố mẹ, giọng con nói với bố mẹ (爸爸妈妈 / tu / tú / Ayah, Ibu + aku).
- `showcase.student.*`.
- `site.home.pc*` (ô nhập mã thẻ ở trang chủ), `site.start.*`.
- Lời robot dẫn đường (`student.intro.*`, `student.story.*`, `student.learn.complete.robot`): giọng bạn bè. zh 你/我, fr tu/je, es tú/yo, id kamu/aku.
- `errors`: `QUEST_*`, `CHEST_NOT_READY`, `ENERGY_INSUFFICIENT`, `ITEM_*`, `AI_NOT_ALLOWED`, `AI_DAILY_CAP`, `AI_CREDIT_INSUFFICIENT`, `AI_COOLDOWN`, `AI_FAILED`, `HINT_*`, `SPEECH_*`, `TALK_*`, `AUDIO_*`, `BUDDY_*`, `NICKNAME_*`, `ARENA_IN_*`, `ARENA_ALREADY_ANSWERED`, `CHALLENGE_*`, `REFERRAL_*`, `SHOWCASE_*`, `PROJECT_NOT_SAVED`, `PROJECT_REQUIREMENTS`, `APP_*`, `FREE_PROJECT_*`, `JR_*`, `SAVE_FAILED`, `DEVICE_NOT_REGISTERED`, `DEVICE_LIMIT_REACHED`, `DEVICE_REMOVAL_LIMIT`, `OTHER_DEVICE_ACTIVE`, `ENROLLMENT_EXPIRED`, `ACTIVATION_LOCKED`, `CODE_INVALID`, `CODE_ALREADY_USED`, `CODE_CANCELLED`, `CODE_EXPIRED`, `CODE_ALREADY_ACTIVATED`, `PROFILE_NOT_FOUND`, `EXAM_ATTEMPTS_EXHAUSTED`, `EXAM_LOCKED`, `EXAM_TIME_UP`, `CAPSTONE_APPROVED`, `CAPSTONE_LOCKED`, `STUDY_LIMIT_REACHED`, `STUDY_CURFEW`.

### 1.2. Lịch sự

- `student.parent.*` (trừ `signedOut`): chế độ phụ huynh, gồm chứng chỉ, nâng cấp, Kim cương, email báo cáo.
- `student.family` còn lại: `title`, `lead`, `current`, `edit`, `remove*`, `name`, `avatar`, `save`, `add`, `ownDevice*`, `attach.*`.
- `buy.*`, `payments.*`, `sharePlay.*`, `courseIntro.*`.
- `auth.*`, `centerAdmin.*`, `showcase.admin.*`, `platform.*`.
- `site.*` còn lại (trang giới thiệu cho phụ huynh và chủ trung tâm). Bản Việt có chữ "em" ở đây là nói về đứa trẻ (ngôi thứ ba), không phải gọi người đọc.
- `errors`: `PIN_*`, `PARENT_*`, `CHILD_NAME_INVALID`, `AVATAR_INVALID`, `FAMILY_*`, `ALREADY_IN_FAMILY`, `ATTACH_*`, `PROFILE_PROTECTED`, `NAME_NOT_CONFIRMED`, `HOLDER_NAME_INVALID`, `LINK_EXPIRED`, `UPGRADE_*`, `TRIAL_ALREADY_USED`, `COUNTRY_REQUIRED`, `PRODUCT_NOT_IN_COUNTRY`, `COURSE_ALREADY_OWNED`, `CERTIFICATE_*`, `PAYMENT_*`, `ORDER_*`, và mọi mã của trung tâm (soạn bài, mã, ví, AI Studio, cổng thanh toán, tên miền...), và mọi mã còn lại không nêu ở 1.1.

### 1.3. Chuỗi cả hai cùng thấy

`common.*`, `errors.generic`, `NETWORK`, `RATE_LIMITED`, `UNAUTHENTICATED`, `NOT_FOUND`, `OTP_*`, `INVALID_*`, `showcase.stage.*`, `showcase.app.*`, `courseIntro.learner.*` (hiện cả trong app của em).

Viết câu không có đại từ ("Kết nối lỗi, thử lại"). Không tránh được thì dùng lịch sự.

## 2. Không bao giờ dịch

**Thương hiệu, sản phẩm:** Moov App, Moov, Moov AI (cả `MOOV AI`), Moov admin, Moov Park Holdings, MOOV (tên trung tâm kho và nội dung chuyển khoản), AI Buddy, Buddy, Studio, Studio Builder, Pass Code. Trong "Moov Knight" chỉ dịch "Knight"; "Moov library" dịch "library".

**Bên thứ ba:** Zalo, Zalo ZNS, VNPAY, PayPal, Stripe, VietQR, SePay, Casso, Google, Google Play, App Store, Apple, iPhone, iPad, Android, Chrome, Safari, YouTube, Facebook, Pixabay, Excel, PowerPoint, Gmail.

**Công nghệ:** Scratch, ScratchJr, App Inventor, TurboWarp, MIT, MIT Media Lab, Tufts University, GPL-3.0, GNU, BSD, Python, JavaScript, TinyDB, HTML, CSV, PDF, DOCX, PPTX, XLSX, TXT, MD, PNG, JPEG, JPG, WebP, MP3, M4A, WAV, QR, PIN, DNS, CNAME, TXT (bản ghi DNS), TTL, URL, IPN, API, HTTPS, IP, PWA.

**Khoá học, kỳ thi:** Cambridge, Pre A1 Starters, Starters, Movers, Flyers, A2 Flyers, A2 Key, B1 Preliminary, KET, PET, IELTS, IELTS Academic, IELTS General Training, TOEIC, CEFR, STEM. Tên phần thi giữ nguyên tiếng Anh ("Starters Speaking", "IELTS Speaking", "TOEIC Writing", "Task 1", "Task 2", "Academic", "General"). Nhãn đáp án IELTS "True / False / Not Given" và tên tiêu chí chấm (`student.writingRoom.criteria.*.name`: Task Achievement, Coherence and Cohesion, Lexical Resource...) giữ tiếng Anh.

**Mã và chuỗi kỹ thuật:** `rk_live_`, `rk_test_`, `sk_`, `whsec_`, TmnCode, HashSecret, Client ID, Client secret, `yourcenter.com`, `moovpark.com`, địa chỉ email mẫu, `MP-XXXX-XXXX-XXXX`, `MV-XXXX`, VND, USD, XP.

**Tên ngôn ngữ:** app tự sinh ở ô chọn. Nếu có chuỗi ghi tên tự gọi (Tiếng Việt, English, 中文, Français, Español, Bahasa Indonesia) thì giữ nguyên; tên ngôn ngữ nằm trong câu văn thì dịch.

**Cú pháp:** `{tham số}`, thẻ `<b>`, `<gem>`, `<link>`, dấu `|`, từ khoá ICU (mục 5).

## 3. Bảng từ

Mỗi ô là lựa chọn cố định. Viết hoa chữ đầu theo vị trí trong câu (bảng viết thường trừ tên riêng).

### 3.1. Người, tài khoản

| English | Tiếng Việt | zh | fr | es | id | Ghi chú |
|---|---|---|---|---|---|---|
| center / centre | trung tâm | 机构 | centre | centro | lembaga | nơi dạy học của khách hàng |
| center owner | chủ trung tâm | 机构负责人 | responsable du centre | titular del centro | pemilik lembaga | |
| teacher | giáo viên, thầy cô | 老师 | enseignant | docente | guru | riêng `student.*`, `showcase.student`: fr "prof", es "profe" |
| student / learner | học sinh, em | 学生 | élève | estudiante | siswa | "other students" trong app của em: 同学 / les autres élèves / otros estudiantes / teman lain |
| child | bé, con | 孩子 | enfant | hijo | anak | nói với phụ huynh: 您的孩子 / votre enfant / su hijo / anak Anda |
| kids (quảng cáo) | bé | 儿童 | enfants | niños | anak | "courses for kids" |
| parent (người lớn) | phụ huynh | 家长 | parent | padres | orang tua | es luôn số nhiều "los padres" |
| your parents / a parent (nói với em) | bố mẹ | 爸爸妈妈 | tes parents | tus padres | orang tuamu | |
| family | gia đình | 家庭 | famille | familia | keluarga | |
| child profile | hồ sơ con | 孩子档案 | profil enfant | perfil infantil | profil anak | |
| profile | hồ sơ | 个人资料 | profil | perfil | profil | |
| account | tài khoản | 账号 | compte | cuenta | akun | |
| nickname | biệt danh | 昵称 | pseudo | apodo | nama panggilan | |
| parent mode | chế độ phụ huynh | 家长模式 | mode parents | modo para padres | mode orang tua | |
| parent area | khu phụ huynh | 家长专区 | espace parents | zona de padres | area orang tua | cùng màn với parent mode, theo chữ tiếng Anh |
| PIN | mã PIN | PIN 码 | code PIN | PIN | PIN | |
| sign in | đăng nhập | 登录 | se connecter | iniciar sesión | masuk | |
| sign out | đăng xuất | 退出登录 | se déconnecter | cerrar sesión | keluar | |
| register / sign up | đăng ký | 注册 | s’inscrire | registrarse | daftar | "register a device": 绑定设备 / enregistrer / registrar / daftarkan |
| password | mật khẩu | 密码 | mot de passe | contraseña | kata sandi | |
| email (địa chỉ) | email | 邮箱 | e-mail | correo | email | thư gửi đi: zh 邮件 |
| verification code / OTP | mã xác minh, mã OTP | 验证码 | code de vérification | código de verificación | kode verifikasi | |
| one-time code | mã OTP | 一次性验证码 | code à usage unique | código de un solo uso | kode sekali pakai | |
| invite | mời | 邀请 | inviter | invitar | undang | |

### 3.2. Mã, tiền, thiết bị

| English | Tiếng Việt | zh | fr | es | id | Ghi chú |
|---|---|---|---|---|---|---|
| activation code | mã kích hoạt | 激活码 | code d’activation | código de activación | kode aktivasi | mã 16 ký tự mở khoá học |
| activate | kích hoạt | 激活 | activer | activar | aktifkan | |
| renewal code | mã gia hạn | 续期码 | code de renouvellement | código de renovación | kode perpanjangan | |
| code batch | lô mã | 激活码批次 | lot de codes | lote de códigos | batch kode | |
| code (đơn vị ví của trung tâm) | code | 码 | code | código | kode | `centerAdmin.wallet.*`, "{n} code": zh "{n} 个码" |
| QR card | thẻ QR | 二维码卡片 | carte QR | tarjeta con QR | kartu QR | |
| wallet | ví | 钱包 | portefeuille | monedero | dompet | |
| balance | số dư | 余额 | solde | saldo | saldo | |
| top up | nạp | 充值 | recharger | recargar | isi ulang | danh từ: recharge / recarga |
| Diamonds | Kim cương | 钻石 | diamants | diamantes | berlian | tiền trong app để dùng AI; không viết hoa giữa câu |
| order | đơn | 订单 | commande | pedido | pesanan | |
| payment | thanh toán | 支付 | paiement | pago | pembayaran | |
| bank transfer | chuyển khoản | 银行转账 | virement bancaire | transferencia bancaria | transfer bank | |
| refund (tiền) | hoàn tiền | 退款 | remboursement | reembolso | pengembalian dana | |
| refunded (code, Diamonds) | đã hoàn | 已退回 | recrédité | devuelto | dikembalikan | không phải tiền; fr, es hợp số với danh từ |
| price | giá | 价格 | prix | precio | harga | |
| list price | giá niêm yết | 原价 | prix normal | precio normal | harga normal | |
| revenue | doanh thu | 收入 | revenus | ingresos | pendapatan | |
| plan / package | gói | 套餐 | formule | plan | paket | gói dung lượng, gói lượt AI cũng dùng từ này |
| bundle / Combo | Combo | 组合套餐 | pack | paquete | paket bundel | gói nhiều khoá |
| free trial | học thử | 免费试学 | essai gratuit | prueba gratuita | uji coba gratis | |
| course shop | cửa hàng khoá | 课程商店 | boutique de cours | tienda de cursos | toko kursus | |
| enrolment | lượt học | 报名记录 | inscription | inscripción | pendaftaran | |
| expiry / access ends | hạn dùng | 有效期 | date d’expiration | vencimiento | masa berlaku | |
| expired | hết hạn | 已过期 | expiré | vencido | kedaluwarsa | |
| renew | gia hạn | 续期 | renouveler | renovar | perpanjang | |
| device | thiết bị, máy | 设备 | appareil | dispositivo | perangkat | |
| custom domain | tên miền riêng | 自定义域名 | domaine personnalisé | dominio propio | domain kustom | |
| branding | thương hiệu | 品牌设置 | identité visuelle | imagen de marca | identitas merek | |
| directory | danh bạ | 机构名录 | annuaire | directorio | direktori | danh sách trung tâm công khai |

### 3.3. Khoá học, soạn bài

| English | Tiếng Việt | zh | fr | es | id | Ghi chú |
|---|---|---|---|---|---|---|
| course | khoá học | 课程 | cours | curso | kursus | |
| course template | mẫu khoá học | 课程模板 | modèle de cours | plantilla de curso | templat kursus | |
| stage (hành trình) | chặng | 阶段 | étape | etapa | tahap | "Stage 2": 第 2 阶段. Trong `student.*`, "chapter" và "module" cũng dùng từ này |
| module (khu quản trị) | module | 单元 | module | módulo | modul | chỉ khi bản Anh viết "module" |
| chapter (khu quản trị) | chương | 章节 | chapitre | capítulo | bab | chỉ khi bản Anh viết "chapter" |
| lesson | bài, bài học | 课 | leçon | lección | pelajaran | "Lesson 3": 第 3 课 |
| activity / exercise | bài tập | 练习 | activité | actividad | aktivitas | một bài nhỏ trong bài học |
| question | câu hỏi | 题目 | question | pregunta | soal | câu hỏi gửi Buddy: 问题 / pertanyaan |
| answer | đáp án, câu trả lời | 答案 | réponse | respuesta | jawaban | |
| draft | nháp | 草稿 | brouillon | borrador | draf | |
| publish / published | xuất bản | 发布 / 已发布 | publier / publié | publicar / publicado | terbitkan / diterbitkan | trạng thái dùng vế sau |
| version | bản | 版本 | version | versión | versi | |
| archive | lưu trữ | 归档 | archiver | archivar | arsipkan | |
| Moov library | Kho Moov | Moov 课程库 | bibliothèque Moov | biblioteca Moov | pustaka Moov | |
| media library | thư viện media | 素材库 | médiathèque | biblioteca multimedia | pustaka media | |
| image library | kho ảnh | 图库 | banque d’images | banco de imágenes | pustaka gambar | |
| AI voice | giọng đọc AI | AI 配音 | voix IA | voz de IA | suara AI | |
| AI marking | AI chấm bài | AI 批改 | correction par IA | corrección con IA | penilaian AI | |
| mark / grade (động từ) | chấm | 批改 | corriger | corregir | nilai | |
| teacher's comment | nhận xét | 老师评语 | commentaire de l’enseignant | comentario del docente | komentar guru | trong app của em: du prof / de tu profe |
| AI helper | trợ lý AI | AI 助手 | assistant IA | asistente de IA | asisten AI | |
| hint | gợi ý | 提示 | indice | pista | petunjuk | |
| cheat sheet | bí kíp | 秘籍 | mémo | guía rápida | catatan bantuan | tờ trợ giúp, không phải gian lận |
| score | điểm | 分数 | score | puntuación | nilai | |
| points | điểm | 分 | points | puntos | poin | |
| progress | tiến độ | 学习进度 | progression | progreso | progres | |
| report (học tập) | báo cáo | 报告 | rapport | informe | laporan | |
| notification | thông báo | 通知 | notification | notificación | notifikasi | |
| review (ôn) | ôn lại | 复习 | réviser | repasar | pelajari lagi | |
| practice | luyện | 练习 | entraînement | práctica | latihan | zh trùng chữ với activity, chấp nhận |
| app | app | 应用 | appli | app | aplikasi | fr trong câu lịch sự: "application" |
| install app | cài app | 安装应用 | installer l’appli | instalar la app | pasang aplikasi | |
| Add to Home Screen | Thêm vào MH chính | 添加到主屏幕 | Sur l’écran d’accueil | Añadir a pantalla de inicio | Tambahkan ke Layar Utama | tên nút của iOS, chép đúng |
| Share (nút Safari) | Chia sẻ | 共享 | Partager | Compartir | Bagikan | tên nút của iOS |

### 3.4. Thi, chứng chỉ, dự án

| English | Tiếng Việt | zh | fr | es | id | Ghi chú |
|---|---|---|---|---|---|---|
| exam | đề thi, bài thi | 考试 | examen | examen | ujian | một đề cụ thể: zh 试卷 |
| exam room / Exams (mục) | phòng thi | 考场 | salle d’examen | sala de exámenes | ruang ujian | tab ngắn: Examens / Exámenes / Ujian |
| mock exam | thi thử | 模拟考试 | examen blanc | simulacro de examen | simulasi ujian | |
| certificate exam | thi chứng chỉ | 证书考试 | examen de certification | examen de certificado | ujian sertifikat | |
| stage checkpoint / stage challenge | thử thách chặng | 阶段挑战 | défi d’étape | reto de etapa | tantangan tahap | |
| quiz / quick questions | câu hỏi nhanh | 小测验 | quiz | preguntas rápidas | kuis | |
| submit | nộp | 提交 | envoyer | entregar | kumpulkan | |
| attempt | lượt, lần thi | 次数 | tentative | intento | percobaan | |
| certificate | chứng chỉ | 证书 | certificat | certificado | sertifikat | |
| grade (trên chứng chỉ) | xếp loại | 等级 | mention | calificación | predikat | không phải lớp học |
| graduation project | dự án tốt nghiệp | 结业项目 | projet final | proyecto final | proyek akhir | |
| project | dự án | 项目 | projet | proyecto | proyek | |
| work (phòng trưng bày) | tác phẩm, sản phẩm | 作品 | création | creación | karya | |
| skill | kỹ năng | 技能 | compétence | habilidad | keterampilan | |
| band (IELTS) | band | 分 | band | banda | band | zh "总分 6.5" |

### 3.5. Kỹ năng và loại bài

| English | Tiếng Việt | zh | fr | es | id | Ghi chú |
|---|---|---|---|---|---|---|
| speaking | luyện nói | 口语 | oral | hablar | berbicara | tên kỹ năng và loại bài; "Speaking practice": 口语练习 / entraînement oral / práctica oral / latihan berbicara |
| writing | viết, bài viết | 写作 | écrit | escribir | menulis | "your writing" (bài em viết): 你的作文 / ton texte / tu texto / tulisanmu |
| listening | bài nghe | 听力 | écoute | escuchar | mendengarkan | |
| reading | đọc | 阅读 | lecture | leer | membaca | |
| pronunciation | phát âm | 发音 | prononciation | pronunciación | pelafalan | |
| vocabulary | từ vựng | 词汇 | vocabulaire | vocabulario | kosakata | |
| grammar | ngữ pháp | 语法 | grammaire | gramática | tata bahasa | |
| vocabulary notebook / Notebook | sổ tay từ vựng | 生词本 | carnet de vocabulaire | cuaderno de vocabulario | buku kosakata | |
| read aloud | đọc to | 朗读 | lecture à voix haute | lectura en voz alta | membaca nyaring | |
| recording | bản thu | 录音 | enregistrement | grabación | rekaman | |
| cue card | thẻ đề | 话题卡 | fiche sujet | tarjeta de tema | kartu topik | |
| Lesson (loại: lý thuyết) | lý thuyết | 知识讲解 | explication | explicación | materi | `student.learn.types.CONTENT` |
| content page | trang nội dung | 内容页 | page de contenu | página de contenido | halaman materi | |
| flashcards | thẻ từ | 记忆卡片 | cartes mémo | tarjetas didácticas | kartu belajar | |
| multiple choice | trắc nghiệm | 选择题 | QCM | opción múltiple | pilihan ganda | |
| fill in (the blanks) | điền từ | 填空题 | texte à trous | completar espacios | isian | |
| matching | nối cặp | 连线题 | association | emparejar | menjodohkan | |
| ordering | sắp xếp | 排序题 | remise en ordre | ordenar | mengurutkan | |
| numeric answer | điền đáp số | 数字填空 | réponse numérique | respuesta numérica | jawaban angka | |
| dialogue | hội thoại | 情景对话 | dialogue | diálogo | dialog | |
| free speaking | nói tự do | 自由对话 | conversation libre | conversación libre | percakapan bebas | nói không theo câu mẫu |
| passage with questions / reading passage | bài đọc | 阅读理解 | compréhension de texte | comprensión de texto | teks bacaan | |
| picture (loại bài) | hình | 图片 | image | imagen | gambar | |
| Robot coding | lập trình Robot | 机器人编程 | programmation du robot | programación del robot | koding Robot | |
| Python / JavaScript coding | lập trình Python, JavaScript | Python / JavaScript 编程 | programmation Python / JavaScript | programación en Python / JavaScript | koding Python / JavaScript | |
| App workshop | Xưởng App | 应用工坊 | atelier d’applis | taller de apps | bengkel aplikasi | |
| Block Stage | Sân khấu Khối | 积木舞台 | scène des blocs | escenario de bloques | panggung blok | |
| Little Stage / Stage Jr / Junior Stage | Sân khấu Bé | 小小舞台 | petite scène | mini escenario | panggung cilik | ba tên tiếng Anh là một thứ |
| Robot grid | lưới Robot | 机器人网格 | grille du robot | cuadrícula del robot | petak Robot | |
| Robot (nhân vật) | Robot | 机器人 | Robot | Robot | Robot | fr "le Robot", es "el Robot" |
| block (lập trình) | khối | 积木 | bloc | bloque | blok | |
| sprite | nhân vật | 角色 | lutin | personaje | sprite | |
| backdrop | phông nền | 背景 | arrière-plan | fondo | latar | |
| costume | trang phục (lập trình) | 造型 | costume | disfraz | kostum | |

### 3.6. Trò chơi hoá

| English | Tiếng Việt | zh | fr | es | id | Ghi chú |
|---|---|---|---|---|---|---|
| streak | chuỗi ngày | 连续学习 | série | racha | streak | "{n}-day streak": 连续学习 {n} 天 / Série : {n} j / Racha: {n} d / Streak {n} hari |
| experience points | điểm kinh nghiệm | 经验值 | points d’expérience | puntos de experiencia | poin pengalaman | viết tắt luôn là XP |
| energy | năng lượng | 能量 | énergie | energía | energi | |
| level | cấp độ | 等级 | niveau | nivel | level | "Lv {level}": zh "Lv {level}", fr "Niv. {level}", es "Nv. {level}", id "Lv {level}" |
| Rookie | Tân binh | 新手 | Recrue | Aprendiz | Pemula | danh hiệu cấp |
| Explorer | Nhà thám hiểm | 探险家 | Explorateur | Explorador | Penjelajah | |
| Knight | Hiệp sĩ | 骑士 | Chevalier | Caballero | Kesatria | |
| Champion | Chiến binh | 冠军 | Champion | Campeón | Juara | |
| Legend | Huyền thoại | 传奇 | Légende | Leyenda | Legenda | |
| badge | huy hiệu | 徽章 | badge | insignia | lencana | |
| quest | nhiệm vụ | 任务 | quête | misión | misi | "Today's quests" |
| chest | rương | 宝箱 | coffre | cofre | peti harta | |
| weekly chest | rương tuần | 每周宝箱 | coffre de la semaine | cofre semanal | peti mingguan | |
| reward | phần thưởng | 奖励 | récompense | recompensa | hadiah | |
| shop | cửa hàng | 商店 | boutique | tienda | toko | cửa hàng Kim cương của em |
| item | vật phẩm, món | 道具 | objet | artículo | item | |
| avatar | avatar, hình đại diện | 头像 | avatar | avatar | avatar | |
| avatar frame | khung avatar | 头像框 | cadre | marco | bingkai | |
| theme (lớp học) | theme | 主题 | thème | tema | tema | |
| outfit | trang phục Robot | 装扮 | tenue | traje | kostum | |
| mascot | linh vật | 吉祥物 | mascotte | mascota | maskot | |
| collectibles | đồ sưu tầm | 收藏品 | objets à collectionner | coleccionables | koleksi | |
| star | sao | 星 | étoile | estrella | bintang | |
| coin | xu | 金币 | pièce | moneda | koin | |
| leaderboard | bảng xếp hạng | 排行榜 | classement | clasificación | papan peringkat | |
| rank / place | hạng | 排名 | rang | puesto | peringkat | "Rank {rank}": 第 {rank} 名 |
| tier | bậc | 段位 | ligue | liga | liga | |
| Bronze / Silver | Đồng / Bạc | 青铜 / 白银 | Bronze / Argent | Bronce / Plata | Perunggu / Perak | bậc Đấu trường |
| Gold / Diamond (bậc) | Vàng / Kim cương | 黄金 / 钻石 | Or / Diamant | Oro / Diamante | Emas / Berlian | |
| rating points | điểm hạng | 排位分 | points de classement | puntos de clasificación | poin peringkat | |
| season | mùa | 赛季 | saison | temporada | musim | |
| Arena | Đấu trường | 竞技场 | Arène | Arena | Arena | |
| match (Đấu trường) | trận | 对战 | partie | partida | pertandingan | |
| duel | đấu, trận | 对决 | duel | duelo | duel | |
| practice duel | đấu thực hành | 实操对决 | duel pratique | duelo práctico | duel praktik | đua làm một bài dự án |
| challenge (danh từ) | thách đấu | 挑战 | défi | reto | tantangan | |
| challenge a friend | thách đấu bạn | 挑战好友 | lancer un défi | lanzar un reto | tantang teman | |
| friendly match | giao hữu | 友谊赛 | partie amicale | partida amistosa | pertandingan persahabatan | |
| Win / Draw / Loss | Thắng / Hoà / Thua | 胜利 / 平局 / 失败 | Victoire / Match nul / Défaite | Victoria / Empate / Derrota | Menang / Seri / Kalah | |
| W / D / L (`resultLetter`) | T / H / B | 胜 / 平 / 负 | V / N / D | V / E / D | M / S / K | một ký tự |
| combo (điểm trả lời liên tiếp) | combo | 连击 | combo | combo | kombo | khác "Combo" gói khoá |
| showcase | phòng trưng bày | 作品展厅 | galerie | galería | galeri karya | |
| remix | remix | 改编 | remix | remix | remix | động từ: remixer / hacer un remix / remix |
| reaction | cảm xúc | 表情回应 | réaction | reacción | reaksi | |
| report (tác phẩm) | báo cáo (vi phạm) | 举报 | signaler | denunciar | laporkan | khác "report" học tập |

### 3.7. Thế giới, bản đồ, môn

| English | Tiếng Việt | zh | fr | es | id |
|---|---|---|---|---|---|
| world | thế giới | 世界 | monde | mundo | dunia |
| map | bản đồ | 地图 | carte | mapa | peta |
| room | phòng | 房间 | salle | sala | ruang |
| Sky Garden (= "Cloud Garden" ở lời robot) | Vườn Trên Mây | 天空花园 | Jardin du ciel | Jardín del cielo | Taman Langit |
| Adventure Jungle | Rừng Phiêu Lưu | 冒险丛林 | Jungle des aventures | Selva de aventuras | Rimba Petualangan |
| Blue Ocean | Đại Dương Xanh | 蔚蓝海洋 | Océan bleu | Océano azul | Samudra Biru |
| Number Pyramid | Kim Tự Tháp Số | 数字金字塔 | Pyramide des nombres | Pirámide de los números | Piramida Angka |
| Space Station | Trạm Vũ Trụ | 太空站 | Station spatiale | Estación espacial | Stasiun Luar Angkasa |
| Robot City | Thành Phố Robot | 机器人城 | Cité des robots | Ciudad de los robots | Kota Robot |
| Ice Kingdom | Vương Quốc Băng | 冰雪王国 | Royaume des glaces | Reino de hielo | Kerajaan Es |
| Fairy-tale Castle | Lâu Đài Cổ Tích | 童话城堡 | Château enchanté | Castillo de cuento | Kastel Dongeng |
| Languages (môn) | Ngoại ngữ | 外语 | Langues | Idiomas | Bahasa |
| Math thinking | Toán tư duy | 数学思维 | Logique mathématique | Pensamiento matemático | Berpikir matematis |
| Science discovery | Khoa học khám phá | 科学探索 | Découverte des sciences | Descubrimiento científico | Jelajah sains |
| Block coding | Lập trình kéo thả | 图形化编程 | programmation par blocs | programación con bloques | koding blok |
| Story start (bước bài học) | Mở chuyện | 故事开场 | Début de l’histoire | Inicio del cuento | Awal cerita |
| Explore | Khám phá | 探索 | Explorer | Explorar | Jelajahi |
| Try it | Thử tay | 动手试试 | Essayer | Probar | Coba |
| Mission | Nhiệm vụ | 任务 | Mission | Misión | Misi |
| Story end | Kết chuyện | 故事结尾 | Fin de l’histoire | Final del cuento | Akhir cerita |

### 3.8. Tên phòng trên bản đồ (`student.map.rooms.names.*`)

| English | Tiếng Việt | zh | fr | es | id |
|---|---|---|---|---|---|
| Castle gate | Cổng lâu đài | 城堡大门 | Porte du château | Puerta del castillo | Gerbang kastel |
| Courtyard | Sân trong | 庭院 | Cour du château | Patio | Halaman dalam |
| Great hall | Đại sảnh | 大厅 | Grande salle | Gran salón | Aula besar |
| Magic library | Thư viện phép thuật | 魔法图书馆 | Bibliothèque magique | Biblioteca mágica | Perpustakaan ajaib |
| Candy kitchen | Bếp kẹo | 糖果厨房 | Cuisine des bonbons | Cocina de dulces | Dapur permen |
| Rainbow garden | Vườn cầu vồng | 彩虹花园 | Jardin arc-en-ciel | Jardín arcoíris | Taman pelangi |
| Bell tower | Tháp chuông | 钟楼 | Clocher | Campanario | Menara lonceng |
| Throne room | Phòng ngai vàng | 王座厅 | Salle du trône | Salón del trono | Ruang takhta |
| Launch pad (`sky-launch`) | Bãi cất cánh | 起飞台 | Piste d’envol | Pista de despegue | Titik lepas landas |
| Little cloud island | Đảo mây nhỏ | 小云岛 | Petite île de nuages | Islita de nubes | Pulau awan kecil |
| Rainbow | Cầu vồng | 彩虹 | Arc-en-ciel | Arcoíris | Pelangi |
| Floating flower garden | Vườn hoa bay | 飘浮花园 | Jardin de fleurs volantes | Jardín de flores flotantes | Taman bunga melayang |
| Wind workshop | Xưởng gió | 风之工坊 | Atelier du vent | Taller del viento | Bengkel angin |
| Cloud clock tower | Tháp đồng hồ mây | 云端钟塔 | Horloge des nuages | Torre del reloj de las nubes | Menara jam awan |
| Star observatory | Đài quan sát sao | 观星台 | Observatoire des étoiles | Mirador de estrellas | Menara pengamat bintang |
| Paradise island | Đảo thiên đường | 天堂岛 | Île paradisiaque | Isla paradisíaca | Pulau surga |
| Forest edge | Bìa rừng | 森林边缘 | Orée de la forêt | Borde del bosque | Tepi hutan |
| Rope bridge | Cầu dây | 绳索桥 | Pont de corde | Puente de cuerda | Jembatan tali |
| Waterfall | Thác nước | 瀑布 | Cascade | Cascada | Air terjun |
| Rock cave | Hang đá | 岩洞 | Grotte rocheuse | Cueva de roca | Gua batu |
| Treehouse | Nhà trên cây | 树屋 | Cabane dans les arbres | Casa del árbol | Rumah pohon |
| Lotus pond | Đầm sen | 荷花池 | Étang aux lotus | Estanque de lotos | Kolam teratai |
| Ancient temple | Đền cổ | 古神庙 | Temple ancien | Templo antiguo | Kuil kuno |
| Treasure valley | Thung lũng kho báu | 宝藏山谷 | Vallée au trésor | Valle del tesoro | Lembah harta karun |
| Sandy beach | Bãi cát | 沙滩 | Plage de sable | Playa de arena | Pantai pasir |
| Coral reef | Rạn san hô | 珊瑚礁 | Récif de corail | Arrecife de coral | Terumbu karang |
| Kelp forest | Rừng tảo | 海藻森林 | Forêt d’algues | Bosque de algas | Hutan rumput laut |
| Shipwreck | Xác tàu đắm | 沉船 | Épave | Barco hundido | Bangkai kapal |
| Glowing jellyfish cave | Hang sứa phát sáng | 发光水母洞 | Grotte aux méduses lumineuses | Cueva de medusas brillantes | Gua ubur-ubur bercahaya |
| Shell city | Thành phố sò | 贝壳城 | Cité des coquillages | Ciudad de las conchas | Kota kerang |
| Clam palace | Cung điện trai | 蚌壳宫殿 | Palais du coquillage géant | Palacio de la almeja | Istana kima |
| Pearl throne | Ngai ngọc trai | 珍珠王座 | Trône de perle | Trono de perlas | Takhta mutiara |
| Desert camp | Lều đường sa mạc | 沙漠营地 | Camp du désert | Campamento del desierto | Perkemahan gurun |
| Oasis | Ốc đảo | 绿洲 | Oasis | Oasis | Oasis |
| Ancient market | Chợ cổ | 古集市 | Marché antique | Mercado antiguo | Pasar kuno |
| Hieroglyph hall | Hành lang chữ tượng hình | 象形文字长廊 | Salle des hiéroglyphes | Sala de los jeroglíficos | Lorong hieroglif |
| Mirror room | Phòng gương | 镜子房间 | Salle des miroirs | Sala de los espejos | Ruang cermin |
| Friendly mummy tomb | Hầm xác ướp hiền lành | 友好木乃伊墓室 | Tombeau de la gentille momie | Tumba de la momia amable | Makam mumi ramah |
| Observatory | Đài thiên văn | 天文台 | Observatoire | Observatorio | Observatorium |
| Treasure room | Phòng kho báu | 藏宝室 | Salle au trésor | Sala del tesoro | Ruang harta karun |
| Launch pad (`space-pad`) | Bệ phóng | 发射台 | Pas de tir | Plataforma de lanzamiento | Landasan peluncuran |
| Ship cabin | Khoang tàu | 飞船船舱 | Cabine du vaisseau | Cabina de la nave | Kabin pesawat antariksa |
| Zero-g garden | Vườn trọng lực | 失重花园 | Jardin en apesanteur | Jardín sin gravedad | Taman tanpa gravitasi |
| Radar station | Đài radar | 雷达站 | Station radar | Estación de radar | Stasiun radar |
| The Moon | Mặt trăng | 月球 | La Lune | La Luna | Bulan |
| Asteroid belt | Vành đai thiên thạch | 小行星带 | Ceinture d’astéroïdes | Cinturón de asteroides | Sabuk asteroid |
| Nebula | Tinh vân | 星云 | Nébuleuse | Nebulosa | Nebula |
| Command center | Trung tâm chỉ huy | 指挥中心 | Poste de commandement | Centro de mando | Pusat komando |
| Charging gate | Cổng nạp điện | 充电大门 | Porte de recharge | Puerta de carga | Gerbang pengisian daya |
| Assembly workshop | Xưởng lắp ráp | 组装车间 | Atelier de montage | Taller de montaje | Bengkel perakitan |
| Rail track | Đường ray | 轨道 | Voie ferrée | Vía del tren | Jalur rel |
| Control room | Phòng điều khiển | 控制室 | Salle de contrôle | Sala de control | Ruang kendali |
| Gear garden | Vườn bánh răng | 齿轮花园 | Jardin des engrenages | Jardín de engranajes | Taman roda gigi |
| Antenna tower | Tháp ăng-ten | 天线塔 | Tour d’antenne | Torre de antenas | Menara antena |
| Data room | Phòng dữ liệu | 数据室 | Salle des données | Sala de datos | Ruang data |
| Energy core | Lõi năng lượng | 能量核心 | Cœur d’énergie | Núcleo de energía | Inti energi |
| Ice shore | Bờ băng | 冰岸 | Rivage gelé | Orilla helada | Pantai es |
| Crystal cave | Hang tinh thể | 水晶洞 | Grotte de cristal | Cueva de cristal | Gua kristal |
| Frozen lake | Hồ đóng băng | 冰冻湖 | Lac gelé | Lago helado | Danau beku |
| Snow village | Làng tuyết | 雪村 | Village enneigé | Aldea nevada | Desa salju |
| Ice bridge | Cầu băng | 冰桥 | Pont de glace | Puente de hielo | Jembatan es |
| Shooting-star hill | Đài sao băng | 流星山丘 | Colline aux étoiles filantes | Colina de las estrellas fugaces | Bukit bintang jatuh |
| Snow castle | Lâu đài tuyết | 冰雪城堡 | Château de neige | Castillo de nieve | Kastel salju |
| Ice throne room | Phòng ngai băng | 寒冰王座厅 | Salle du trône de glace | Salón del trono de hielo | Ruang takhta es |

## 4. Trình bày

### 4.1. Riêng từng tiếng

**zh**
- Dấu toàn chiều rộng: ，。！？：；（）“”《》、. Không có dấu cách trước hay sau các dấu này.
- Có một dấu cách giữa chữ Hán và chữ Latin hay số: "使用 Scratch 编程", "还剩 3 天". `{tham số}` là số, mã, email, tên Latin thì cách hai bên; là chữ Hán (`{kid}`) thì không.
- Tên khoá đặt trong “” như bản Anh. Số đếm đi kèm lượng từ: {n} 个, {n} 节课, {n} 道题, {n} 天, {n} 次.
- Dấu ba chấm: "…". Dấu " · " giữ như bản Anh. Nút: 2 đến 4 chữ, động từ (保存, 继续, 再试一次).
- Không dùng 他/她/TA cho người chưa biết giới tính: lặp lại danh từ (孩子, 学生).

**fr**
- Khoảng trắng hẹp không ngắt U+202F trước `:` `;` `?` `!`, và bên trong « » ("« Carte »" viết là `« Carte »`). Không chèn vào giờ (14:30), URL, hay cú pháp ICU. Trong JSON được viết `\u202f`.
- Dùng « » thay cho “ ”. Dấu lược luôn là ’ (U+2019).
- Viết hoa kiểu câu: chỉ chữ đầu và tên riêng ("Mode parents", "Jardin du ciel"). Giữ dấu trên chữ hoa (É, À).
- Nút, tab, menu: **động từ nguyên thể** ("Enregistrer", "Continuer", "Réessayer") cho cả em lẫn người lớn. Mệnh lệnh (tu/vous) chỉ dùng trong câu văn.

**es**
- Mở và đóng đủ ¿ ? và ¡ !. Ngoặc kép “ ”. Viết hoa kiểu câu.
- Nút, tab, menu: **động từ nguyên thể** ("Guardar", "Continuar", "Volver a intentar"). Mệnh lệnh (tú/usted) chỉ dùng trong câu văn.
- Tránh từ chỉ dùng ở một vùng (ordenador, computadora → "equipo" hoặc "dispositivo"; móvil, celular → "teléfono"; coger → "tomar" hoặc "recoger").

**id**
- Viết hoa kiểu câu. "Anda" luôn hoa A, "kamu" viết thường. Ngoặc kép “ ”.
- Nút, tab, menu: **gốc động từ dạng mệnh lệnh**, không tiền tố me- ("Simpan", "Lanjut", "Kirim", "Coba lagi"). Tên mục là danh từ ("Beranda", "Peta", "Toko").
- Không có số nhiều: không lặp từ sau con số ("{n} pelajaran", không "pelajaran-pelajaran").

### 4.2. Độ dài nút và tab

fr và es thường dài hơn tiếng Anh 20 đến 40%. Mục tiêu: tab dưới đáy tối đa 10 ký tự, nút tối đa 20 ký tự (hoặc không dài quá bản Anh 30%). Dài quá thì bỏ mạo từ, bỏ bổ ngữ đã rõ từ ngữ cảnh ("Guardar", không "Guardar los cambios"). id cũng ưu tiên một, hai từ.

Tab của em (`student.hub.home`, `map`, `me`): 首页, 地图, 我的 · Accueil, Carte, Moi · Inicio, Mapa, Yo · Beranda, Peta, Aku.

### 4.3. Số, tiền, ngày

Số, tiền, ngày do mã định dạng (`{n, number}`, `{date}`, `{amount}`): **để nguyên**. Chỉ với số gõ thẳng trong câu:

| | zh | fr | es | id |
|---|---|---|---|---|
| Hàng nghìn | 1,500 | 1 500 | 1500; 25.000 | 1.500 |
| Thập phân | 0.5 | 0,5 | 0,5 | 0,5 |
| Phần trăm | 80% | 80 % | 80% | 80% |
| 25,000đ | 25,000 越南盾 | 25 000 VND | 25.000 VND | 25.000 VND |
| 1 USD | 1 美元 | 1 USD | 1 USD | 1 USD |

Ví dụ cách gõ trong ô nhập (`centerAdmin.exam.config.tablePlaceholder`, "10, 4.5") giữ nguyên, vì máy đọc dấu chấm.

### 4.4. Chuỗi mã tách ra

Giữ đúng số mục và đúng dấu tách:

- Dấu phẩy ASCII `,`: `student.hub.weekdays` (7 mục, bắt đầu từ thứ hai) và `site.edu.card3Tags`. zh cũng dùng `,`, không dùng `，`. Không đặt dấu phẩy bên trong một mục.
  - zh `周一,周二,周三,周四,周五,周六,周日`; fr `Lu,Ma,Me,Je,Ve,Sa,Di`; es `Lu,Ma,Mi,Ju,Vi,Sá,Do`; id `Sen,Sel,Rab,Kam,Jum,Sab,Min`.
- Dấu `|`: danh sách `site.worlds.*.s1l`... Còn `| Moov App` cuối tiêu đề trang (`metaTitle`) giữ nguyên.

## 5. Quy tắc ICU

1. Giữ nguyên tên `{param}`, thẻ `<b>…</b>`, `<gem></gem>`, `<link>…</link>`, dấu `|`, từ khoá `plural`, `select`, `other`, `YEAR`, `number`, `#`. Được đổi vị trí tham số và thẻ trong câu. Không thêm, không bớt.
2. Plural: zh và id chỉ có `other`. fr và es có `one`, `many`, `other` (`many` dành cho số hàng triệu: chép nhánh `other`, thêm "de" trước danh từ). Trong fr, `one` gồm cả 0 và 1, nên nhánh `one` luôn viết `#`, không gõ số "1".
3. Nhánh `=0`, `=1` có ở bản Anh thì giữ (kể cả nhánh rỗng `=0 {}`). Không tự thêm.
4. Bản Anh không có plural (ví dụ "{n} lessons to go") thì **không thêm plural** (tham số có thể không phải số). Viết câu không phụ thuộc số ít, số nhiều: "Leçons restantes : {n}", "Lecciones pendientes: {n}".
5. Dấu `'` ASCII là ký tự thoát của ICU: đứng trước `{ } # < > |` hay một `'` khác là nuốt mất cú pháp. fr luôn dùng ’ (`l’{name}`, không `l'{name}`). es, id không dùng `'` sát ngoặc.
6. `centerAdmin.activityEditor.fillTextHint` có `'{{'1'}}'` để in ra `{{1}}`: chép đúng từng ký tự.
7. Trong JSON, dấu `"` trong câu phải thoát. Dùng ngoặc kép in của từng tiếng thì không cần.
8. `courseIntro`: `{kid}` là giữa câu, `{Kid}` là đầu câu (mã tự viết hoa). `kidSmall` và `kidBig` dịch giống nhau: 孩子 · votre enfant · su hijo · anak Anda. Giới từ đặt ngoài tham số ("de {kid}", "à {kid}").

Ví dụ thật:

**Plural** (`student.hub.daysLeft`): `{count, plural, =0 {Ends today} one {# day left} other {# days left}}`

```
zh: {count, plural, =0 {今天到期} other {还剩 # 天}}
fr: {count, plural, =0 {Se termine aujourd’hui} one {# jour restant} many {# de jours restants} other {# jours restants}}
es: {count, plural, =0 {Termina hoy} one {Queda # día} many {Quedan # de días} other {Quedan # días}}
id: {count, plural, =0 {Berakhir hari ini} other {Sisa # hari}}
```

**Select** (`centerAdmin.wallet.minTopup.perPeriod`): `{credits} codes per {period, select, YEAR {year} other {month}}`

```
zh: 每{period, select, YEAR {年} other {月}} {credits} 个码
fr: {credits} codes par {period, select, YEAR {an} other {mois}}
es: {credits} códigos por {period, select, YEAR {año} other {mes}}
id: {credits} kode per {period, select, YEAR {tahun} other {bulan}}
```

**Thẻ** (`student.ai.turn.ask.hint`): `This hint uses <b>{cost} Diamonds<gem></gem></b>. You have <b>{balance}</b>.` (`<gem></gem>` là biểu tượng, đứng ngay sau chữ Kim cương)

```
zh: 这个提示要用 <b>{cost} 钻石<gem></gem></b>。你现在有 <b>{balance}</b>。
fr: Cet indice coûte <b>{cost} diamants<gem></gem></b>. Tu en as <b>{balance}</b>.
es: Esta pista cuesta <b>{cost} diamantes<gem></gem></b>. Tienes <b>{balance}</b>.
id: Petunjuk ini memakai <b>{cost} berlian<gem></gem></b>. Kamu punya <b>{balance}</b>.
```

**Dấu `|`** (`site.worlds.robot.s2l`): `Repeat|Draw shapes|Find the bug`

```
zh: 重复|画图形|找错误
fr: Répéter|Dessiner des formes|Trouver l’erreur
es: Repetir|Dibujar figuras|Encontrar el error
id: Mengulang|Menggambar bentuk|Mencari kesalahan
```

## 6. Không đoán giới tính (fr, es)

Học sinh, giáo viên, phụ huynh đều chưa biết giới tính. **fr không dùng dấu chấm giữa (·)**, không dùng "(e)". es không dùng "@", "x", "-e", "(a)".

Cách làm, theo thứ tự:

1. Viết lại để không phải hợp giống:

| Tránh | fr | es |
|---|---|---|
| "Are you ready?" | On y va ? | ¿Empezamos? |
| "Welcome back" | Ravi de te revoir | ¡Qué bueno verte de nuevo! |
| "You are signed in" | Connexion réussie | Sesión iniciada |
| "You are not registered" | Inscription introuvable | No encontramos tu registro |
| "Great job, you're first!" | Bravo, première place ! | ¡Muy bien, primer puesto! |

2. Dùng từ không đổi theo giống: élève, enfant, responsable, parents · estudiante, docente, profe, padres.
3. Không còn cách thì dùng giống đực chung theo chuẩn (fr "un ami", es "su hijo"). Danh hiệu trò chơi (Explorateur, Campeón) được coi là tên riêng.

## 7. Chỗ dễ dịch sai

| Khoá | Tiếng Anh | Nghĩa đúng |
|---|---|---|
| `code` nói chung | code | Bốn nghĩa: mã kích hoạt; đơn vị ví trung tâm (`centerAdmin.wallet.*`, `codes.wizard.credit`, `centerAdmin.credit`); mã OTP; mã lập trình (`student.learn.codeView.*`, fr "code", es "código", zh 代码, id "kode") |
| `student.hub.me` | Me | Tab hồ sơ của em ("Của tôi") |
| `student.map.review` | Review | Ôn lại bài. Ở khu quản trị "Review" thường là duyệt |
| `student.exam.flagged`, `flag` | Marked, Mark to review | Đánh dấu để xem lại, **không phải** chấm bài |
| `centerAdmin.certificates.requests.grade` | Grade | Xếp loại trên chứng chỉ; `centerAdmin.writings.*` "Grade", "To grade" mới là chấm bài |
| `student.family.remove` | Lock | Khoá hồ sơ con (ngừng đăng nhập), không xoá dữ liệu: désactiver, desactivar, nonaktifkan, 停用 |
| `student.learn.types.TALK` | Free speaking | Nói tự do, không phải "miễn phí" |
| `student.ai.*` | free turns, turn | Lượt dùng AI miễn phí, không phải "quay" |
| `student.hub.daysLeft`, `student.exam.left` | left | Còn lại, không phải "bên trái" |
| `student.learn.codeGrid.run`, `step` | Run, Step | Chạy chương trình; "Step" là chạy từng khối một |
| `site.directory.profile.coursesSave` | Save {amount} | Tiết kiệm (rẻ hơn), không phải nút Lưu |
| `centerAdmin.codes.send.preview.subjectLabel` | Subject | Tiêu đề thư; nơi khác "Subject" là môn học |
| `student.practiceHub.number`; `codeText.testN` | Test | Đề luyện số mấy; còn `testN` là ca kiểm thử mã (测试用例) |
| `student.learn.appBuilder.shakeTest` | Test shake | Nút thử lắc máy |
| `student.arena.tip` / `buy.product.combo` | combo / Bundle | Điểm thưởng trả lời liên tiếp / gói nhiều khoá |
| `student.arena.friendly` | Friendly | Trận giao hữu, không tính điểm; không phải "thân thiện" |
| `student.exam.status.blank` / `learn.fill.blank` | Blank | Bỏ trống, chưa làm / chỗ trống số mấy |
| `student.exams.drawn` | {n} questions each time | Mỗi lần thi bốc ngẫu nhiên {n} câu |
| `student.map.trailBackpack` | My course | Nút mở khoá học (hình ba lô) |
| `student.hub.codeSubmit` | Unlock | Mở khoá học bằng mã |
| `*.learn.stages.*` / `BLOCK_STAGE` | stage | Chặng của bài học / sân khấu |
| `centerAdmin.studio.template.hint` | skeleton | Khung sườn khoá học, không phải bộ xương |
| `student.arena.slots.confirm` | Lock in answer | Chốt đáp án |
