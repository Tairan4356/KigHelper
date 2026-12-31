(() => {
  'use strict';

  const STORAGE_LANG_KEY = 'kigusay_site_lang';
  const STORAGE_THEME_KEY = 'kigusay_site_theme';
  const SEED_COLOR = '#e91e63'; // Sakura Pink (matches Android app preset_color_pink)
  const VIDEO_BVID = 'BV1Yz2yz7E7b';

  const VIDEO_PARTS = {
    'zh-CN': 1,
    'zh-TW': 2,
    en: 3,
    ja: 4,
  };

  const LOCALE_LABELS = {
    'zh-CN': '简体中文',
    'zh-TW': '繁體中文',
    en: 'English',
    ja: '日本語',
  };

  /**
   * Translation dictionaries.
   * zh-CN is captured from the default HTML markup at startup.
   */
  const TRANSLATIONS = {
    'zh-CN': {},

    'zh-TW': {
      'meta.title': '娃語 | 娃娃的神之嘴 — 專為 Kiger 設計的輔助溝通工具',
      'meta.description': '送給 Kiger 的輔助溝通 App：鎖定螢幕直出快捷短語、內建與第三方美顏相機頁、集合碼擴列卡片與掃碼時光軸。',
      'brand.name': '娃語',
      'lang.auto': '跟隨系統',
      'nav.themeTooltip': '切換淺色／深色模式',

      'hero.title': '娃語 | 娃娃的神之嘴',
      'hero.subtitle': '送給 Kiger 的輔助溝通 App',
      'hero.cloudNote': '「雲·娃語」已上線！不限裝置，點開即用！',
      'hero.chipPlatform': 'Android 9.0+',
      'hero.chipI18n': '多語言支援',
      'hero.chipLicense': 'GPL v3 開源',
      'hero.versionSummary': '新增多語言國際化、遙控器控制、歌詞外顯與音色優化',
      'hero.btnGithub': '立即下載 (GitHub)',
      'hero.btnGitee': '國內鏡像 (Gitee)',
      'hero.btnCloud': '雲·娃語（網頁版）',
      'hero.linkRepo': 'GitHub 倉庫',
      'hero.linkBilibili': '作者 B 站',
      'hero.linkQQ': '內測回饋群 (1103795582)',
      'hero.linkSponsor': '支持作者',

      'video.caption': '📺 示範影片：看一看娃語如何改變你的溝通體驗',

      'feat1.title': '💬 快捷短語：鎖定螢幕直出，即點即說',
      'feat1.lead': '戴上頭殼、化身角色的那一刻，指紋與臉部辨識幾乎完全失效。在吵雜的場次或外拍現場，反覆輸入密碼解鎖手機非常折騰。',
      'feat1.p1.h': '免解鎖直達',
      'feat1.p1.d': '告別戴頭殼、穿緊身衣還得輸密碼的崩潰瞬間，點亮螢幕就能直接使用；支援靈動島與狀態列膠囊，隨時一鍵秒回。',
      'feat1.p2.h': '超大字幕 + 角色聲線',
      'feat1.p2.d': '點擊卡片即可滿版顯示大字並同步語音朗讀，支援依場景自由分組、展示圖片、播放影片與臨時自由打字朗讀。',
      'feat1.tip': '請授予應用程式在鎖定螢幕顯示的權限，部分機型可能需要同時開啟懸浮視窗或顯示在其他應用程式上層權限。',

      'feat2.title': '📷 相機頁：聊完就拍，告別來回切換',
      'feat2.lead': '把相機直接搬進娃語，在和同好或攝影師溝通完的下一秒，順手就能切到相機頁開啟集郵模式，再也不用退回桌面到處找相機。',
      'feat2.p1.h': '內建輕量相機',
      'feat2.p1.d': '自帶順手的內建拍攝頁面，支援多焦段變焦與構圖參考線，還能一鍵切換掃碼模式。',
      'feat2.p2.h': '一鍵直達第三方美顏相機',
      'feat2.p2.d': '習慣用美顏相機、B612、輕顏、醒圖等第三方美顏相機？綁定後就能一鍵拉起對應拍照頁面，拍完順暢回到娃語繼續聊！',

      'feat3.title': '🪪 擴列卡片：一碼通掃，場後永不失聯',
      'feat3.lead': '在同人場或外拍現場與同好認親時，逐一打開不同 App 翻個人主頁太費工夫。用專屬次元名片，把所有社群帳號收進一張卡片裡。',
      'feat3.p1.h': '一碼集結「集合碼」',
      'feat3.p1.d': '將 Instagram、X、Facebook、B站、QQ 等多個平台的聯絡方式打包成同一個 QR Code，場次認親只需掏出一次碼。',
      'feat3.p2.h': '「掃碼紀錄」與時光軸',
      'feat3.p2.d': '掃描對方的 QR Code，自動辨識名片並收進時光軸，與當天拍下的集郵照片排在一起。活動結束後順著時間回顧，再也不會忘記剛剛合照的同好或攝影是誰！',

      'feat4.title': '🎙️ 離線語音：變娃也能開口說話',
      'feat4.lead': '無需連網，完全於裝置端離線執行保護隱私。支援自由匯入本地語音模型，賦予你的角色最貼合人設的專屬聲線。',
      'feat4.p1.h': '多維度聲線微調',
      'feat4.p1.d': '支援針對語速、音調與表現力等多項參數細緻調整，還原理想的角色聲音表現。',
      'feat4.p2.h': '自由匯入模型與音訊',
      'feat4.p2.d': '既可匯入裝置端語音模型，也能為單條短語直接綁定自訂音訊檔案，點擊即播。',

      'cloud.title': '☁️ 雲·娃語：全平台即開即用',
      'cloud.lead': '適用於 iOS 等無法安裝原生 Android 應用程式的裝置，打開瀏覽器即可使用，涵蓋核心溝通功能，方便快捷。',
      'cloud.tip': '點擊瀏覽器選單將「雲·娃語」加到主畫面，離線也能正常使用，獲得近似原生應用的體驗。',
      'cloud.cta': '立即體驗網頁版',

      'more.title': '✨ 更多功能',
      'more.subtitle': '除了 Kiger，娃語同樣適合暫時失聲、嗓音不適或需要靜音交流的夥伴。',
      'more.f1.title': '即時通知與狀態列膠囊',
      'more.f1.desc': '常駐背景時自動顯示即時通知，適配各品牌系統的靈動島與狀態列膠囊設計，實現高頻互動「秒回」應用。',
      'more.f2.title': '短語分組與匯入匯出',
      'more.f2.desc': '依場次、外拍、日常自由分組管理，並支援一鍵匯入匯出短語預設檔，輕鬆備份與分享。',
      'more.f3.title': '個人化外觀與動態配色',
      'more.f3.desc': '支援自訂主題配色、字型大小、深色模式與導覽列配置，打造最順手的專屬介面。',
      'more.f4.title': '橫向與平板適配',
      'more.f4.desc': '支援橫向顯示與大螢幕裝置，巨幕字型更醒目，遠處攝影師也能一眼看清。',
      'more.f5.title': '多語言介面與朗讀',
      'more.f5.desc': '內建简体中文、繁體中文、English、日本語介面，並可單獨指定語音朗讀語言。',
      'more.f6.title': '場次時光軸',
      'more.f6.desc': '把當天拍下的集郵照片與掃碼紀錄依時間串聯歸檔，活動結束後輕鬆回顧每一場相遇。',

      'community.title': '🎀 同好交流群',
      'community.desc': '歡迎加入官方群組，交流使用體驗、回饋新需求，或分享你調校的專屬角色離線語音聲線與短語包。',
      'community.qrAlt': 'QQ 群組 QR Code',
      'community.qrHint': '手機 QQ 掃碼加群',
      'community.qqTitle': '娃語 | KiguSay 內測回饋群',
      'community.qqNumber': '群號：1103795582',
      'community.joinQQ': '加入群組',
      'community.bilibili': '作者 B 站',

      'sponsor.title': '💖 支持與贊助',
      'sponsor.desc': '娃語是一款完全免費且開源的專案。如果它曾在場次或外拍現場幫到過你，歡迎幫專案點一顆 Star，或請作者喝一杯珍奶，為後續更新與國際化維護發電 ⚡',
      'sponsor.afdian': '愛發電支持',
      'sponsor.patreon': 'Patreon 支持',
      'sponsor.star': 'GitHub Star',
      'sponsor.note': '你的每一顆 Star、每一次回饋與贊助，都是讓娃語走得更遠的動力！',

      'contrib.title': '🤝 特別鳴謝與貢獻者',
      'contrib.subtitle': '感謝以下夥伴透過程式碼提交、問題回饋或建議等方式對娃語提供的無私幫助（排名不分先後）。',

      'footer.dedication': '獻給所有熱愛 Kigurumi 文化的同好，以及每一個在沉默中努力傳遞心意的靈魂 💫',
      'footer.translate': '協助翻譯',

      'common.close': '關閉',
      'shot.main': '快捷短語介面',
      'shot.camera': '相機拍照頁面',
      'shot.toolbox': '擴列卡片介面',
      'shot.voice': '語音設定與微調介面',
      'shot.cloud': '雲·娃語網頁版介面',
    },

    en: {
      'meta.title': 'KiguSay | Voice of the Doll Divine — Communication Companion for Kigers',
      'meta.description': 'A communication companion app for Kigers: lock-screen quick phrases, built-in & third-party beauty camera tab, Contact QR social cards, and scan history timeline.',
      'brand.name': 'KiguSay',
      'lang.auto': 'Follow system',
      'nav.themeTooltip': 'Switch light / dark theme',

      'hero.title': 'KiguSay | Voice of the Doll Divine',
      'hero.subtitle': 'A communication companion app built for Kigers',
      'hero.cloudNote': 'KiguSay Cloud is live! Works on any device—just open and speak!',
      'hero.chipPlatform': 'Android 9.0+',
      'hero.chipI18n': 'Multi-language',
      'hero.chipLicense': 'GPL v3 Open Source',
      'hero.versionSummary': 'Multi-language i18n, remote control, lyrics display & smoother voice setup',
      'hero.btnGithub': 'Download (GitHub)',
      'hero.btnGitee': 'China Mirror (Gitee)',
      'hero.btnCloud': 'KiguSay Cloud (Web)',
      'hero.linkRepo': 'GitHub Repo',
      'hero.linkBilibili': 'Author on Bilibili',
      'hero.linkQQ': 'QQ Group (1103795582)',
      'hero.linkSponsor': 'Support Us',

      'video.caption': '📺 Demo Video: See how KiguSay upgrades your convention experience',

      'feat1.title': '💬 Quick Phrases: Speak Straight from the Lock Screen',
      'feat1.lead': 'The moment you suit up in your kigurumi mask and hadatai, fingerprint sensors and Face ID stop working. Typing passcodes over and over on a noisy convention floor is pure chaos.',
      'feat1.p1.h': 'Zero Unlocking Needed',
      'feat1.p1.d': 'Wake your screen and tap to speak right away—no passcode hassle in gloves and a mask. Supports status-bar capsules and Dynamic Island for instant return.',
      'feat1.p2.h': 'Big Screen Text + Character Voice',
      'feat1.p2.d': 'One tap flashes huge readable text while speaking it aloud. Organize phrases into groups, show images, play videos, or type freely on the fly.',
      'feat1.tip': 'Please grant lock screen display permission. Some devices may also require overlay / display over other apps permission.',

      'feat2.title': '📷 Camera Tab: Chat, Snap, Repeat Without App-Hopping',
      'feat2.lead': 'With a camera tab built right into KiguSay, you can finish chatting with a photographer or attendee and jump straight into photo ops—no hunting through your home screen.',
      'feat2.p1.h': 'Built-in Lightweight Camera',
      'feat2.p1.d': 'Ready to shoot with multi-lens zoom and framing grid lines, plus a one-tap switch to QR scanning mode.',
      'feat2.p2.h': 'One-Tap Third-Party Beauty Cameras',
      'feat2.p2.d': 'Prefer BeautyCam, Meitu, B612, or Ulike? Bind your favorite camera app once and launch straight into its shooting screen, then glide right back to KiguSay!',

      'feat3.title': '🪪 Social Card: One QR to Connect, Zero Missed Friends',
      'feat3.lead': 'At conventions and photoshoots, flipping through five different apps to share your profiles is a hassle. Keep all your socials together on one custom character card.',
      'feat3.p1.h': 'All-in-One Contact QR',
      'feat3.p1.d': 'Pack your X (Twitter), Instagram, Facebook, Telegram, Bilibili, and more into a single QR code so new friends only need to scan once.',
      'feat3.p2.h': 'Scan History & Timeline',
      'feat3.p2.d': 'Scan someone’s QR code to automatically save their card to your Timeline right next to the photos you took that day—never forget who you posed with after the con!',

      'feat4.title': '🎙️ Offline Voice: Give Your Character a Voice',
      'feat4.lead': 'Runs completely offline on your device to protect your privacy. Import local voice models to give your character a voice that truly matches their personality.',
      'feat4.p1.h': 'Fine-Tuned Voice Controls',
      'feat4.p1.d': 'Dial in speed, pitch, and expressiveness to craft the exact character voice you have in mind.',
      'feat4.p2.h': 'Import Voice Models & Custom Audio',
      'feat4.p2.d': 'Import on-device voice models or attach custom audio clips to individual phrases for instant one-tap playback.',

      'cloud.title': '☁️ KiguSay Cloud: Ready on Any Device',
      'cloud.lead': 'On iOS or another non-Android device? Open KiguSay Cloud directly in your browser for quick, install-free communication.',
      'cloud.tip': 'Use your browser menu to add KiguSay Cloud to your Home Screen—it even works offline like a native app.',
      'cloud.cta': 'Try Web Version',

      'more.title': '✨ More Features',
      'more.subtitle': 'Beyond Kigurumi, KiguSay is also built for temporary voice loss, vocal fatigue, or any moment you need quiet communication.',
      'more.f1.title': 'Live Notification & Status Capsule',
      'more.f1.desc': 'Stays ready in the background with live notifications and capsule support so you can jump back in with a single tap.',
      'more.f2.title': 'Phrase Groups & Import/Export',
      'more.f2.desc': 'Sort phrases by convention, photoshoot, or daily use, and import or export packs to back up and share effortlessly.',
      'more.f3.title': 'Custom Themes & Dynamic Color',
      'more.f3.desc': 'Personalize theme colors, fonts, text sizes, dark mode, and navigation bar layout to fit your style.',
      'more.f4.title': 'Landscape & Tablet Ready',
      'more.f4.desc': 'Supports horizontal mode and tablets for extra-large display text that photographers can read from afar.',
      'more.f5.title': 'Multi-Language UI & Speech',
      'more.f5.desc': 'Includes English, Simplified Chinese, Traditional Chinese, and Japanese interfaces, with an independent speech language setting.',
      'more.f6.title': 'Convention Timeline',
      'more.f6.desc': 'Keeps the photos you took and the QR codes you scanned organized chronologically so every meetup is easy to revisit.',

      'community.title': '🎀 Community & Feedback',
      'community.desc': 'Join the community to share voice presets and phrase packs, exchange tips, or suggest new features!',
      'community.qrAlt': 'QQ Group QR Code',
      'community.qrHint': 'Scan with QQ to join',
      'community.qqTitle': 'KiguSay Beta & Feedback Group (CN)',
      'community.qqNumber': 'QQ Group: 1103795582',
      'community.joinQQ': 'Join QQ Group',
      'community.bilibili': 'Author on Bilibili',

      'sponsor.title': '💖 Support the Project',
      'sponsor.desc': 'KiguSay is completely free and open source. If it ever saved the day at a convention or photoshoot, leave a Star on GitHub or buy the author a drink to power future updates ⚡',
      'sponsor.afdian': 'Support on Afdian',
      'sponsor.patreon': 'Support on Patreon',
      'sponsor.star': 'Star on GitHub',
      'sponsor.note': 'Every Star, piece of feedback, and pledge helps KiguSay go even further!',

      'contrib.title': '🤝 Special Thanks & Contributors',
      'contrib.subtitle': 'Huge thanks to everyone who helped improve KiguSay through code, feedback, and ideas (in no particular order).',

      'footer.dedication': 'Dedicated to everyone who loves Kigurumi culture, and to every soul reaching out in silence 💫',
      'footer.translate': 'Help Translate',

      'common.close': 'Close',
      'shot.main': 'Quick Phrases Screen',
      'shot.camera': 'Camera Screen',
      'shot.toolbox': 'Social Card Screen',
      'shot.voice': 'Voice Settings Screen',
      'shot.cloud': 'KiguSay Cloud Web App',
    },

    ja: {
      'meta.title': '着ぐ声 | ドールの神ボイス — 着ぐるみさんのためのコミュニケーション支援アプリ',
      'meta.description': 'Kiger・着ぐるみさんのためのコミュニケーション支援アプリ。ロック画面からのクイックフレーズ、内蔵＆外部美肌カメラ起動、連絡先QRソーシャルカードとタイムラインに対応。',
      'brand.name': '着ぐ声',
      'lang.auto': 'システムに従う',
      'nav.themeTooltip': 'ライト／ダークテーマを切り替え',

      'hero.title': '着ぐ声 | ドールの神ボイス',
      'hero.subtitle': 'Kiger・着ぐるみさんのためのコミュニケーション支援アプリ',
      'hero.cloudNote': 'クラウド版「着ぐ声」公開中！端末を選ばず、開いてすぐ使える！',
      'hero.chipPlatform': 'Android 9.0+',
      'hero.chipI18n': '多言語対応',
      'hero.chipLicense': 'GPL v3 オープンソース',
      'hero.versionSummary': '多言語対応・リモコン操作・歌詞表示・ボイス設定の最適化を追加',
      'hero.btnGithub': 'ダウンロード (GitHub)',
      'hero.btnGitee': '中国ミラー (Gitee)',
      'hero.btnCloud': 'クラウド版（Web）',
      'hero.linkRepo': 'GitHub リポジトリ',
      'hero.linkBilibili': '作者の Bilibili',
      'hero.linkQQ': '交流グループ (1103795582)',
      'hero.linkSponsor': '作者を支援',

      'video.caption': '📺 デモ動画：着ぐ声でイベントでのコミュニケーションがどう変わるかチェック',

      'feat1.title': '💬 クイックフレーズ：ロック画面から即おしゃべり',
      'feat1.lead': 'お面をかぶって肌タイを着た瞬間、指紋認証も顔認証も反応しなくなります。にぎやかなイベント会場やロケ撮影で、毎回パスコードを入力するのは大変です。',
      'feat1.p1.h': 'ロック解除なしでそのまま起動',
      'feat1.p1.d': 'お面＆肌タイ姿でのパスコード入力とはお別れ。画面を点けるだけですぐに使え、ステータスバーのカプセル表示からワンタップで瞬時に復帰できます。',
      'feat1.p2.h': 'どデカ文字 ＋ キャラボイス',
      'feat1.p2.d': 'カードをタップするだけで画面いっぱいに文字を表示し、同時に音声で読み上げ。グループ分け・画像表示・動画再生・自由入力にも対応しています。',
      'feat1.tip': 'ロック画面表示の権限を許可してください。機種によっては「他のアプリの上に重ねて表示」権限も必要になる場合があります。',

      'feat2.title': '📷 カメラタブ：会話からそのまま撮影へ、アプリ往復ゼロ',
      'feat2.lead': 'カメラ機能をアプリ内に統合。カメラマンさんや参加者とやり取りした次の瞬間、そのままカメラタブへ切り替えてツーショ撮影へ進めます。',
      'feat2.p1.h': '軽快な内蔵カメラ',
      'feat2.p1.d': 'ズームやグリッド線に対応した内蔵カメラを搭載し、QRコード読み取りモードにもワンタップで切り替え可能です。',
      'feat2.p2.h': 'お気に入りの美肌カメラをワンタップ起動',
      'feat2.p2.d': 'BeautyCam・B612・Ulike・Meitu などのサードパーティ製カメラを登録しておけば、ボタンひとつで撮影画面を直接呼び出せます！',

      'feat3.title': '🪪 ソーシャルカード：QRひとつで名刺交換、イベント後も迷子ゼロ',
      'feat3.lead': 'イベント会場やロケ先でSNSを交換するたび、複数のアプリを行き来するのは大変。あなただけの推し名刺にすべてのSNSアカウントをまとめられます。',
      'feat3.p1.h': '全部入りの「連絡先QR」',
      'feat3.p1.d': 'X（Twitter）・Instagram・Facebook・Telegram・Bilibili などの連絡先を1つのQRコードに集約。1回スキャンしてもらうだけで交換完了です。',
      'feat3.p2.h': '「スキャン履歴」＆タイムライン',
      'feat3.p2.d': '相手のQRコードをスキャンすると名刺を自動認識してタイムラインに保存。その日撮った写真と一緒に時系列で並ぶので、イベント後も「さっき撮ったあの人誰だっけ？」と迷いません！',

      'feat4.title': '🎙️ オフライン音声：着ぐるみ姿でもキャラの声でおしゃべり',
      'feat4.lead': 'ネット接続不要の完全ローカル動作でプライバシーも安心。ローカル音声モデルを読み込んで、キャラのイメージにぴったりの声を設定できます。',
      'feat4.p1.h': '細かなボイス調整',
      'feat4.p1.d': '話す速度・声の高さ・表現力まで細かくチューニングし、理想のキャラボイスを再現できます。',
      'feat4.p2.h': '音声モデル＆カスタム音声の読み込み',
      'feat4.p2.d': 'オフライン音声モデルの読み込みはもちろん、お気に入りの音声ファイルをフレーズに直接紐づけて再生することも可能です。',

      'cloud.title': '☁️ クラウド版「着ぐ声」：どの端末でもすぐ使える',
      'cloud.lead': 'iOS など Android 以外の端末でも、ブラウザを開くだけでコアなコミュニケーション機能を手軽に利用できます。',
      'cloud.tip': 'ブラウザのメニューからホーム画面に追加すると、オフライン環境でもアプリ感覚で使えます。',
      'cloud.cta': 'Web版を試してみる',

      'more.title': '✨ その他の機能',
      'more.subtitle': '着ぐるみ文化だけでなく、一時的に声が出せないときや喉を休めたいとき、静かにやり取りしたい場面でも活躍します。',
      'more.f1.title': 'ライブ通知＆ステータスバー復帰',
      'more.f1.desc': 'バックグラウンド待機中も通知やカプセル表示からワンタップで瞬時にアプリへ戻れます。',
      'more.f2.title': 'グループ管理＆書き出し・読み込み',
      'more.f2.desc': 'イベント・ロケ・日常などシーン別に整理でき、プリセットのバックアップや共有もかんたんです。',
      'more.f3.title': '外観カスタマイズ＆ダイナミックカラー',
      'more.f3.desc': 'テーマカラー・フォントサイズ・ダークモード・ナビゲーションバー配置まで自分好みに調整できます。',
      'more.f4.title': '横画面・タブレット対応',
      'more.f4.desc': '横向き表示や大画面タブレットにも対応し、離れた場所のカメラマンさんにもはっきり伝わります。',
      'more.f5.title': '多言語UI＆読み上げ言語設定',
      'more.f5.desc': '日本語・English・简体中文・繁體中文のUIを内蔵し、読み上げ言語も個別に指定できます。',
      'more.f6.title': 'イベントタイムライン',
      'more.f6.desc': 'その日に撮影した写真とスキャンした連絡先を時系列でまとめて振り返ることができます。',

      'community.title': '🎀 コミュニティ・フィードバック',
      'community.desc': '使い心地の共有や新機能のご提案、キャラ声プリセットやフレーズ集の交換など、ぜひ気軽にご参加ください！',
      'community.qrAlt': 'QQグループ QRコード',
      'community.qrHint': 'QQアプリでスキャンして参加',
      'community.qqTitle': '着ぐ声 | KiguSay 交流グループ（中国語）',
      'community.qqNumber': 'グループ番号：1103795582',
      'community.joinQQ': 'グループに参加',
      'community.bilibili': '作者の Bilibili',

      'sponsor.title': '💖 応援と支援',
      'sponsor.desc': '着ぐ声は完全無料・オープンソースのプロジェクトです。イベントや撮影の現場で役に立ったら、GitHub で Star を押したり、ドリンク一杯分の差し入れで開発を応援していただけると嬉しいです ⚡',
      'sponsor.afdian': '愛発電 (Afdian) で支援',
      'sponsor.patreon': 'Patreon で支援',
      'sponsor.star': 'GitHub で Star',
      'sponsor.note': '皆さまからの Star、フィードバック、ご支援のひとつひとつが進化の原動力です！',

      'contrib.title': '🤝 スペシャルサンクス・コントリビューター',
      'contrib.subtitle': 'コードの貢献やフィードバック、アイデア提供などで着ぐ声を支えてくださった皆さまに感謝します（順不同）。',

      'footer.dedication': 'Kigurumi 文化を愛するすべての仲間たち、そして声なき世界で想いを届けようとするすべての魂へ 💫',
      'footer.translate': '翻訳に協力する',

      'common.close': '閉じる',
      'shot.main': 'クイックフレーズ画面',
      'shot.camera': 'カメラ撮影画面',
      'shot.toolbox': 'ソーシャルカード画面',
      'shot.voice': 'ボイス設定画面',
      'shot.cloud': 'クラウド版「着ぐ声」画面',
    },
  };

  /** Snapshot the initial Simplified Chinese DOM text so switching back to zh-CN always works. */
  function captureDefaultStrings() {
    const dict = TRANSLATIONS['zh-CN'];
    dict['meta.title'] = document.title;
    const descMeta = document.querySelector('meta[name="description"]');
    if (descMeta) {
      dict['meta.description'] = descMeta.getAttribute('content') || '';
    }

    document.querySelectorAll('[data-i18n]').forEach((el) => {
      const key = el.getAttribute('data-i18n');
      if (key && !(key in dict)) {
        dict[key] = el.textContent.trim();
      }
    });

    document.querySelectorAll('[data-i18n-html]').forEach((el) => {
      const key = el.getAttribute('data-i18n-html');
      if (key && !(key in dict)) {
        dict[key] = el.innerHTML.trim();
      }
    });

    document.querySelectorAll('[data-i18n-alt]').forEach((el) => {
      const key = el.getAttribute('data-i18n-alt');
      if (key && !(key in dict)) {
        dict[key] = el.getAttribute('alt') || '';
      }
    });

    document.querySelectorAll('[data-i18n-tooltip]').forEach((el) => {
      const key = el.getAttribute('data-i18n-tooltip');
      if (key && !(key in dict)) {
        dict[key] = el.getAttribute('content') || '';
      }
    });

    document.querySelectorAll('[data-i18n-headline]').forEach((el) => {
      const key = el.getAttribute('data-i18n-headline');
      if (key && !(key in dict)) {
        dict[key] = el.getAttribute('headline') || '';
      }
    });

    document.querySelectorAll('[data-i18n-desc]').forEach((el) => {
      const key = el.getAttribute('data-i18n-desc');
      if (key && !(key in dict)) {
        dict[key] = el.getAttribute('description') || '';
      }
    });
  }

  /** Map any BCP-47 language tag (e.g. zh-Hant-TW, ja-JP, en-US) to a supported site locale. */
  function normalizeLocale(raw) {
    if (!raw) return null;
    const tag = String(raw).trim().toLowerCase().replace(/_/g, '-');
    if (tag === 'zh-tw' || tag === 'zh-hk' || tag === 'zh-mo' || tag.startsWith('zh-hant')) {
      return 'zh-TW';
    }
    if (tag.startsWith('zh')) {
      return 'zh-CN';
    }
    if (tag.startsWith('ja')) {
      return 'ja';
    }
    if (tag.startsWith('en')) {
      return 'en';
    }
    return null;
  }

  /** Detect preferred locale from browser/OS system languages, defaulting to English internationally. */
  function detectSystemLocale() {
    const candidates = Array.isArray(navigator.languages) && navigator.languages.length
      ? navigator.languages
      : [navigator.language || navigator.userLanguage || 'zh-CN'];

    for (const candidate of candidates) {
      const normalized = normalizeLocale(candidate);
      if (normalized) return normalized;
    }
    return 'en';
  }

  function hasTranslation(locale) {
    return Boolean(TRANSLATIONS[locale] && Object.keys(TRANSLATIONS[locale]).length > 0);
  }

  function resolveInitialPreference() {
    const urlLang = new URLSearchParams(window.location.search).get('lang');
    if (urlLang) {
      const normalized = normalizeLocale(urlLang);
      if (normalized) return { preference: normalized };
    }

    try {
      const saved = localStorage.getItem(STORAGE_LANG_KEY);
      if (saved === 'auto') return { preference: 'auto' };
      const normalized = normalizeLocale(saved);
      if (normalized) return { preference: normalized };
    } catch (_) {
      // Ignore storage access errors in restricted contexts
    }

    return { preference: 'auto' };
  }

  function updateDemoVideo(locale) {
    const iframe = document.getElementById('demo-video-iframe');
    if (!iframe) return;
    const part = VIDEO_PARTS[locale] || 1;
    const targetSrc = `//player.bilibili.com/player.html?bvid=${VIDEO_BVID}&p=${part}&autoplay=0`;
    if (iframe.getAttribute('src') !== targetSrc) {
      iframe.setAttribute('src', targetSrc);
    }
  }

  function applyLocale(preference) {
    const requestedLocale = preference === 'auto' ? detectSystemLocale() : preference;
    const effectiveLocale = hasTranslation(requestedLocale) ? requestedLocale : 'zh-CN';
    const dict = TRANSLATIONS[effectiveLocale] || TRANSLATIONS['zh-CN'];
    const fallback = TRANSLATIONS['zh-CN'];

    const lookup = (key) => (key in dict ? dict[key] : fallback[key]);

    document.documentElement.lang = effectiveLocale;
    if (lookup('meta.title')) {
      document.title = lookup('meta.title');
    }
    const descMeta = document.querySelector('meta[name="description"]');
    if (descMeta && lookup('meta.description')) {
      descMeta.setAttribute('content', lookup('meta.description'));
    }

    document.querySelectorAll('[data-i18n]').forEach((el) => {
      const value = lookup(el.getAttribute('data-i18n'));
      if (value !== undefined) el.textContent = value;
    });

    document.querySelectorAll('[data-i18n-html]').forEach((el) => {
      const value = lookup(el.getAttribute('data-i18n-html'));
      if (value !== undefined) el.innerHTML = value;
    });

    document.querySelectorAll('[data-i18n-alt]').forEach((el) => {
      const value = lookup(el.getAttribute('data-i18n-alt'));
      if (value !== undefined) el.setAttribute('alt', value);
    });

    document.querySelectorAll('[data-i18n-tooltip]').forEach((el) => {
      const value = lookup(el.getAttribute('data-i18n-tooltip'));
      if (value !== undefined) el.setAttribute('content', value);
    });

    document.querySelectorAll('[data-i18n-headline]').forEach((el) => {
      const value = lookup(el.getAttribute('data-i18n-headline'));
      if (value !== undefined) el.setAttribute('headline', value);
    });

    document.querySelectorAll('[data-i18n-desc]').forEach((el) => {
      const value = lookup(el.getAttribute('data-i18n-desc'));
      if (value !== undefined) el.setAttribute('description', value);
    });

    updateDemoVideo(effectiveLocale);

    const langLabel = document.getElementById('lang-button-label');
    if (langLabel) {
      langLabel.textContent = LOCALE_LABELS[effectiveLocale] || '简体中文';
    }

    const langMenu = document.getElementById('lang-menu');
    if (langMenu && langMenu.value !== preference) {
      langMenu.value = preference;
    }
  }

  function setupLanguageSwitcher() {
    const langMenu = document.getElementById('lang-menu');
    const langDropdown = document.getElementById('lang-dropdown');
    if (!langMenu) return;

    const { preference } = resolveInitialPreference();
    applyLocale(preference);

    langMenu.addEventListener('change', () => {
      const selected = langMenu.value || 'auto';
      try {
        localStorage.setItem(STORAGE_LANG_KEY, selected);
      } catch (_) {
        // Ignore storage write errors
      }
      applyLocale(selected);
      if (langDropdown) {
        langDropdown.open = false;
      }
    });
  }

  function applyTheme(mode) {
    const html = document.documentElement;
    html.classList.remove('mdui-theme-auto', 'mdui-theme-light', 'mdui-theme-dark');
    const nextClass = mode === 'dark' ? 'mdui-theme-dark' : mode === 'light' ? 'mdui-theme-light' : 'mdui-theme-auto';
    html.classList.add(nextClass);

    const btn = document.getElementById('theme-toggle');
    if (btn) {
      btn.icon = mode === 'dark' ? 'dark_mode' : mode === 'light' ? 'light_mode' : 'brightness_auto';
    }
  }

  function setupThemeControls() {
    if (window.mdui?.setColorScheme) {
      window.mdui.setColorScheme(SEED_COLOR);
    }

    let currentMode = 'auto';
    try {
      const saved = localStorage.getItem(STORAGE_THEME_KEY);
      if (saved === 'light' || saved === 'dark' || saved === 'auto') {
        currentMode = saved;
      }
    } catch (_) {
      // Ignore storage errors
    }
    applyTheme(currentMode);

    const toggleBtn = document.getElementById('theme-toggle');
    if (!toggleBtn) return;

    const order = ['auto', 'light', 'dark'];
    toggleBtn.addEventListener('click', () => {
      const next = order[(order.indexOf(currentMode) + 1) % order.length];
      currentMode = next;
      try {
        localStorage.setItem(STORAGE_THEME_KEY, currentMode);
      } catch (_) {
        // Ignore storage errors
      }
      applyTheme(currentMode);
    });
  }

  function setupLightbox() {
    const dialog = document.getElementById('lightbox-dialog');
    const dialogImg = document.getElementById('lightbox-img');
    const closeBtn = document.getElementById('lightbox-close');
    if (!dialog || !dialogImg) return;

    document.querySelectorAll('[data-lightbox-src]').forEach((trigger) => {
      trigger.addEventListener('click', () => {
        const src = trigger.getAttribute('data-lightbox-src');
        const title =
          trigger.querySelector('.gallery-caption')?.textContent?.trim() ||
          trigger.querySelector('img')?.getAttribute('alt') ||
          trigger.getAttribute('data-lightbox-title') ||
          '';
        dialog.headline = title;
        dialogImg.src = src;
        dialogImg.alt = title;
        dialog.open = true;
      });
    });

    if (closeBtn) {
      closeBtn.addEventListener('click', () => {
        dialog.open = false;
      });
    }
  }

  function init() {
    captureDefaultStrings();
    setupThemeControls();
    setupLanguageSwitcher();
    setupLightbox();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
