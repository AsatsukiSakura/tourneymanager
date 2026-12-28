import { readFileSync, readdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));
const LOCALES_DIR = resolve(__dirname, '../src/i18n/locales');
const LOCALES = ['zh-CN', 'zh-TW', 'en', 'ja'];
const BASE_LOCALE = 'zh-CN';

// Proper nouns allowed to contain CJK/Kana/Hangul/CJK-punctuation in en.json (default empty).
const EN_CJK_WHITELIST = [];

// Matches CJK ideographs, Kana, Hangul, Bopomofo, CJK punctuation, and fullwidth forms.
// Excludes general Unicode symbols/punctuation (—, –, …, ·, →, ≥, ≤, ×, σ, Σ, ★, ●, −).
const EN_FORBIDDEN_RE =
  /[\u1100-\u11FF\u2E80-\u2EFF\u2F00-\u2FDF\u3000-\u303F\u3040-\u309F\u30A0-\u30FF\u3100-\u312F\u3130-\u318F\u31F0-\u31FF\u3400-\u4DBF\u4E00-\u9FFF\uAC00-\uD7AF\uF900-\uFAFF\uFF00-\uFF60\uFF65-\uFF9F\uFFE0-\uFFE6]/g;

// Strictly Simplified-Chinese-only characters NOT used in standard Taiwan Traditional Chinese.
// Intentionally excludes `台` (e.g., 管理台 / 裁判台 are idiomatic in Taiwan) and valid shared chars
// like 復, 注, 系, 游, 余, 干, 划, 占, 才, 斗, 里, 后, 准, 汇, 面, 表, 蒙, etc.
const ZH_TW_SIMPLIFIED_ONLY = new Set([
  // High-frequency strictly-SC forms
  ...'这个们为来时会说对国学关开没经发过进还种样实现点问题将与动头从长间内两应',
  ...'当产处话该给让认识见觉设计证试语请调课谁谈读变训议记讲许论访评词译详误',
  ...'诱询诚诺诸谋谓谢谨谦谱赛资费赚赔购赋赏赐赖质贵贷贸贺贼账贴贯贫败货贩贪',
  ...'责贤贱贮贞负财贝',
  // UI / tournament / tech strictly-SC forms
  ...'录删选项击页编辑数据网络链接绑缓创传输载导图标签栏单显隐闭换审滤筛缩扩展',
  ...'层级组织队员战争胜决轮阵竞技场馆规奖励罚违弃权补参观众频视线断连续暂终结',
  ...'启运态况错确总体区范围额满遗独联归档历纪',
  // General strictly-SC forms (verified absent from Taiwan TC standard orthography)
  ...'爱碍罢办帮宝报备笔币毕边宾沧仓车尘惩迟齿冲丑础触辞聪丛达带担胆弹灯敌递',
  ...'电垫东冻栋兑顿夺堕儿尔阀飞废纷丰风凤肤辐抚妇盖赶冈刚钢纲岗巩构顾挂广龟',
  ...'轨柜汉轰红鸿护华画怀坏欢环唤黄绘获机积极鸡际济继绩剂驾监坚检减简践舰剑鉴',
  ...'键浆酱胶阶节洁届紧尽惊净纠旧举剧惧绝军骏凯壳颗垦恳夸块宽矿亏蜡蓝兰拦烂劳',
  ...'类离礼丽隶俩怜帘莲练炼粮辆辽猎临邻龄领刘龙楼卢炉鲁陆驴虑罗萝逻锣妈玛码马',
  ...'买卖麦迈猫么门闷梦弥谜灭悯亩难闹拟宁农浓欧盘苹凭扑铺朴迁钱潜浅枪强桥窍亲',
  ...'轻倾庆穷驱趋劝扰热荣锐闰洒萨伞扫杀闪伤烧摄申渗绳圣尸师湿适势饰释寿书属术',
  ...'竖帅双顺硕丝松颂搜苏诉肃虽随岁孙损坛叹汤涛腾条铁厅听统涂团弯万卫稳乌污无',
  ...'吴务雾习戏细虾辖吓峡侠闲险县宪乡响萧销啸协胁携写兴汹锈须虚悬勋寻迅压鸦鸭',
  ...'哑亚严研盐颜厌阳养瑶摇尧遥业叶爷医仪蚁艺亿忆义亦异荫营蝇硬拥佣涌优忧邮犹',
  ...'鱼渔娱誉吁郁渊园圆缘远愿约跃钥粤云匀蕴杂灾赞赃脏泽择赠债涨赵针侦诊镇挣郑',
  ...'职执纸滞钟肿昼皱骤猪烛嘱筑驻专砖转装状壮浊兹纵钻缀储户屏软弹馈昵淘晋撤掉',
  ...'邀蔵',
  // Note: remove any char that could be valid TC in Taiwan
]);
// Ensure `台` and shared TC-valid chars are never flagged in zh-TW.
for (const allowed of [
  '台', '復', '注', '系', '游', '藏', '余', '干', '划', '占', '才', '斗', '里', '后', '准', '面', '表',
  '展', '搜', '接', '淘', '撤', '邀', '申', '硬', '掉', '松', '板', '虫', '舍', '吓', '范', '适',
  '準', '內', '處', '實', '圖', '選', '錄', '證', '設', '組', '編', '網', '線', '隊', '賽', '審',
  '進', '過', '開', '關', '對', '點', '總', '體', '經', '結', '變', '轉', '傳', '載', '導', '標',
  '籤', '欄', '單', '顯', '隱', '閉', '換', '濾', '篩', '縮', '擴', '層', '級', '織', '員', '戰',
  '爭', '勝', '決', '輪', '陣', '競', '場', '館', '規', '獎', '勵', '罰', '違', '棄', '權', '補',
  '參', '觀', '眾', '頻', '視', '斷', '連', '續', '暫', '終', '啟', '運', '態', '況', '錯', '確',
  '區', '範', '圍', '額', '滿', '遺', '獨', '聯', '歸', '檔', '歷', '紀', '為', '來', '時', '會',
  '說', '國', '學', '沒', '發', '還', '種', '樣', '現', '問', '題', '將', '與', '動', '頭', '從',
  '長', '間', '兩', '應', '當', '產', '話', '該', '給', '讓', '認', '識', '見', '覺', '計', '試',
  '語', '請', '調', '課', '誰', '談', '讀', '訓', '議', '記', '講', '許', '論', '訪', '評', '詞',
  '譯', '詳', '誤', '誘', '詢', '誠', '諾', '諸', '謀', '謂', '謝', '謹', '謙', '譜', '資', '費',
  '賺', '賠', '購', '賦', '賞', '賜', '賴', '質', '貴', '貸', '貿', '賀', '賊', '賬', '貼', '貫',
  '貧', '敗', '貨', '販', '貪', '責', '賢', '賤', '貯', '貞', '負', '財', '貝',
]) {
  ZH_TW_SIMPLIFIED_ONLY.delete(allowed);
}
// Wait: remove invalid stray `蔵` (Japanese shinjitai) if not needed — actually `蔵` IS Simplified/Shinjitai-only in zh-TW!
ZH_TW_SIMPLIFIED_ONLY.add('蔵');

// Unambiguously PRC-Simplified-only characters that are NOT valid Japanese Kanji (Joyo / Shinjitai).
// Valid Japanese Joyo/Shinjitai kanji are explicitly preserved.
const JA_JOYO_SHINJITAI_ALLOWLIST = new Set([
  ...'体学国会戦変実検選設録確証済数対単双残届囲権処当絵図気経総続編転軽遅過運違',
  ...'団点帰応拡撃挿掲払断条楽様沢灯画県礼税縁訳読買賛辞険雑験駅黒与号区万声尽属',
  ...'乱旧浮湾湿潜炉独狭献療盗称系著蔵虫蚕蛮装誉迅迎近返随麦',
  // Additional valid Japanese kanji that resemble SC chars
  ...'仮価伝充余併来両乗乱亀互亜仏像偽償優元党全内円写処刊切刷券刺剤効勧労包励化',
  ...'卑協南却巻圧厚参反収台各周咲唱営器図圧塩増声壮売夏夕外多夜夢大天太夫失奇奉',
  ...'奨学宅宝実審対専尉尋寿将専小少届属履歳岩島巣差己市布師帯帰帳平幹庁広廃座延',
  ...'建弁弾強当形影往待後従得御微徳心必忘応忠快念怒怖思怠急性格恐恵悔悟悪悲情惑',
  ...'惜惨想意愛感慈態慎慌慣成戦戯戻房所扇手打扱扶批承技把抑抗抜択抱抵抹押抽担拉',
  ...'拍拒抜拘招拝拠拡括拳拾持指挙挑挟振挿捕捜捨据捻授掌排掘掛採探接控推掲描提揚',
  ...'換握揮援揺損搬携摘摩撃撤撮操擦支改攻放政故敏救敗教散敬数整敵敷文斉斜断新方',
  ...'施旅旋族旗既日旧旨早旬昇明易昔星映春昨昼時晩普景晴晶暑暖暗暮暴曇曲更書替最',
  ...'月有服朝期未末本札机朽杉材村束条来杯東松板析枕林枚果枝枠枯架柄某染柔柱査栄',
  ...'校株核根格栽桁桃案桑桜桟梅梓梗梨棄検棋棒棚棟森棲棺椅植椎検業極楽概構槍様槙',
  ...'槽標模権横樹橋機欄欠次欧欲欺款歌歓止正武歩歯歳歴死殉殊残殖殴段殺殻殿母毎毒',
  ...'比毛氏民気水氷永汁求汎汗汚江池決汽沈没沖河沸油治沼沿況泉泊法泡波泣泥注泰泳',
  ...'洋洗洞津洪活派流浄浅浜浦浪浮浴海浸消涙涯液涼淑淡淫深混添清渇済渉渋渓減渡渦',
  ...'温測港湖湧湯湾湿満源準溝溶溺滅滋滑滝滞滴漁漂漆漏演漠漢漫漬漸潔潜潰潤潮澄激',
  ...'濁濃濠濡濯火灯灰災炎炭点為烈無焦然焼照煩煮熊熟熱燃燥爆爪爵父爽片版牛牧物特',
  ...'犠犬犯状狂狙狩独狭猛猟猪猫献猶猿獄獣玄率玉王玩珍珠班現球理琴瑠璃瓜瓦瓶甘甚',
  ...'生産用田由甲申男町画界畏畑畔留畜畝略番異畳疎疑疲疫病症痘痛痢痴療癒発登白百',
  ...'的皆皇皮皿盆益盛盗盟監盤目盲直相盾省眉看県真眠眼着睡督睦瞬瞳矛矢知短石砂研',
  ...'砕砲破硝硫硬碁碑確磁磨礁示礼社祈祉祖祝神祥票祭禁禍福禅私秋科秒秘租秩称移税',
  ...'程稚種稲稼稽稿穀穂積穏穴究空突窃窒窓窟窮窯立竜章童端競竹笑笛符第筆等筋筒答',
  ...'策箇算管箱節範築篤簡簿籍米粉粋粒粗粘粛精糖系紀約紅紋納純紙級紛素紡索紫累細',
  ...'紳紹紺終組経結絞絡給統絵絶絹継綜維綱網綴綻綿緊総緑緒線締編緩緯練縁縄縛縦縫',
  ...'縮績繁繊織繕繭繰罪置罰署羊美群義羽翁翌習翻翼老考者耐耕耗耳聖聞聴職肉肌肖肝',
  ...'股肢肥肩肯育肺胃背胎胞胴胸能脂脅脇脈脊脚脱脳腎腐腕腰腸腹腺膚膜膝膨臓臣臨自',
  ...'臭至致興舌舎舗舞舟航般舶船艇艦良色芋芝芯花芳芸芽苗若苦英茂茎茶草荒荘荷菊菌',
  ...'菓菜華落葉著葬蒸蓄薪薦薄薬薮藍藤藩藻虎虐虚虜虫虹蚊蛇蛍蛮融血衆行術街衛衝衣',
  ...'表衰衷袋袖被裁裂装裏裕補裸製裾複褐褒襟襲西要覆見規視覚覧親観角解触言訂討訓',
  ...'託記訟訪設許訳訴診証詐評詞詠詣試詩詰話該詳誇誉誌認誓誕誘語誠誤説読誰課調談',
  ...'請論諭諮諸諾謀謁謄謎謙講謝謡謹識譜警議譲護谷豆豊象豪豚貝貞負財貧貨販貫責貯',
  ...'貰貴買貸費貼貿賀賃賄資賊賠賦質賭頼購贈賛赤赦走赴起超越趣足距跡路跳践踊踏蹴',
  ...'躍身車軌軍軒軟転軸軽較載輝輩輪輸轄辛辞辱農辺込迅迎近返迫迭述迷追退送逃逆透',
  ...'逐逓途通逝速造連逮週進逸遂遅遇遊運遍過道達違遜遠遣適遭遮遵遷選遺避還部郵郷',
  ...'都酌配酒酔酢酪酬酵酷酸醒採重野量金針釣鈍鈴鉄鉛鉢鉱銀銃銅銘銭鋭鋳鋼錠錦錬錯',
  ...'鍋鍛鍵鎌鎖鎮鏡鐘長門閉開閑間関閣閥閲闇防阻附降限陛院陣除陥陪陰陳陵陶陸険陽',
  ...'隅隆隊階随隔際障隠隣隷隻雄雅集雇雌雑離難雨雪雲零雷電需震霊霜霧露青静非面革',
  ...'靴韓音韻響頂頃項順須預頑頒頓領頭頻頼題額顔顕願類顧風飛食飢飯飲飼飽飾餅養餌',
  ...'館首香馬駄駅駆駐駒騎騒騰驚骨高髪鬼魂魅魔魚鮮鯨鳥鶏鳴鶴鹿麗麦麻黄黒黙鼓鼻齢',
  // Kanji also valid in Japanese (even if shared with SC)
  ...'注回名因固在地方日早明有期木本毛水火王用田由甲申白目示立系',
]);

const JA_SIMPLIFIED_ONLY = new Set([
  ...'这们为时说关开没发进还种样现问题将动头从长间内两产话该给让认识见觉计试语请',
  ...'调课谁谈训议记讲许论访评词详误诱询诚诺诸谋谓谢谨谦谱赛资费赚赔购赋赏赐赖质',
  ...'贵贷贸贺贼账贴贯贫败货贩贪责贤贱贮贞负财贝',
  ...'删项页编辑据网络链接绑缓创传输载导标签栏显隐闭换审滤筛缩层级组织队员争胜决轮',
  ...'阵竞场馆规奖励罚违弃补观众频视线连暂终结启态况错范额遗联归档历纪',
  ...'爱碍罢办帮宝报备笔币毕边宾沧仓车尘惩齿冲丑础触创聪丛达带担胆弹敌递电垫东冻',
  ...'栋斗兑顿夺堕儿尔阀飞废纷丰风凤肤辐抚妇盖赶冈刚钢纲岗巩构顾挂广龟轨柜汉轰红',
  ...'鸿护华划怀坏欢环唤黄汇获机积鸡际济继绩剂驾监坚减简践舰剑鉴键浆酱胶阶节洁紧',
  ...'惊净纠举剧惧绝军骏凯壳颗垦恳夸块宽矿亏蜡蓝兰拦烂劳类离丽隶俩怜帘莲练炼粮辆',
  ...'辽猎临邻龄领刘龙楼卢鲁陆驴虑罗萝逻锣妈玛码马卖迈猫么门闷梦弥谜灭悯亩难闹拟',
  ...'宁农浓欧盘苹凭扑铺朴迁钱浅枪强桥窍亲倾庆穷驱趋劝扰热荣锐闰洒萨伞扫杀闪伤烧',
  ...'摄申渗绳圣尸师适势饰释寿书术竖帅顺硕丝松颂搜苏诉肃虽随岁孙损坛叹汤涛腾铁厅',
  ...'听统涂弯卫稳乌污无吴务雾习戏细虾辖吓峡侠闲宪乡响萧销啸协胁携写兴汹锈须虚悬',
  ...'勋寻压鸦鸭哑亚严研盐颜厌阳养瑶摇尧遥业叶爷医仪蚁艺亿忆义亦异荫营蝇硬拥佣涌',
  ...'优忧邮犹鱼渔娱吁郁渊园圆远愿约跃钥粤云匀蕴灾赃脏择赠债涨赵针侦诊镇挣郑职执',
  ...'纸滞钟肿昼皱骤猪烛嘱筑驻专砖状壮浊兹纵钻缀储户屏软弹馈账昵淘晋撤掉',
  ...'个录设选证战实检确',
]);
for (const allowed of JA_JOYO_SHINJITAI_ALLOWLIST) {
  JA_SIMPLIFIED_ONLY.delete(allowed);
}

function flatten(obj, prefix = '', out = {}) {
  for (const [k, v] of Object.entries(obj)) {
    const key = prefix ? `${prefix}.${k}` : k;
    if (v !== null && typeof v === 'object' && !Array.isArray(v)) {
      flatten(v, key, out);
    } else if (typeof v === 'string') {
      out[key] = v;
    } else {
      throw new Error(`Non-string leaf value at "${key}" (${Array.isArray(v) ? 'array' : typeof v})`);
    }
  }
  return out;
}

/**
 * Extracts vue-i18n `{placeholder}` names from a message string.
 * Respects `|` plural branches by taking the union of placeholders across branches.
 */
function extractPlaceholders(str) {
  const vars = new Set();
  const branches = str.split('|');
  for (const branch of branches) {
    // Match `{name}` while skipping literal syntax like `{'@'}`
    const re = /\{([^{}]+)\}/g;
    let m;
    while ((m = re.exec(branch)) !== null) {
      const inner = m[1].trim();
      if (/^'.*'$/.test(inner) || /^".*"$/.test(inner)) continue;
      vars.add(inner);
    }
  }
  return vars;
}

function hasUnbalancedBraces(str) {
  let depth = 0;
  for (const ch of str) {
    if (ch === '{') depth++;
    else if (ch === '}') {
      depth--;
      if (depth < 0) return true;
    }
  }
  return depth !== 0;
}

function findChars(str, forbiddenSet) {
  const found = new Set();
  for (const ch of str) {
    if (forbiddenSet.has(ch)) found.add(ch);
  }
  return [...found];
}

function main() {
  const errors = [];
  const dicts = {};

  for (const locale of LOCALES) {
    const filePath = resolve(LOCALES_DIR, `${locale}.json`);
    let raw;
    try {
      raw = readFileSync(filePath, 'utf8');
    } catch (err) {
      errors.push(`[${locale}] Cannot read ${filePath}: ${err.message}`);
      continue;
    }
    let parsed;
    try {
      parsed = JSON.parse(raw);
    } catch (err) {
      errors.push(`[${locale}] Invalid JSON in ${filePath}: ${err.message}`);
      continue;
    }
    if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
      errors.push(`[${locale}] Root JSON value must be an object`);
      continue;
    }
    try {
      dicts[locale] = flatten(parsed);
    } catch (err) {
      errors.push(`[${locale}] ${err.message}`);
    }
  }

  console.log('i18n key counts:');
  for (const locale of LOCALES) {
    const count = dicts[locale] ? Object.keys(dicts[locale]).length : 0;
    console.log(`  ${locale.padEnd(6)} ${count} keys`);
  }

  if (Object.keys(dicts).length !== LOCALES.length) {
    reportAndExit(errors);
  }

  const allKeys = new Set();
  for (const locale of LOCALES) {
    for (const k of Object.keys(dicts[locale])) allKeys.add(k);
  }
  const sortedKeys = [...allKeys].sort();

  // 1. Exact same leaf key set across all 4 locales
  const baseKeys = new Set(Object.keys(dicts[BASE_LOCALE]));
  for (const locale of LOCALES) {
    if (locale === BASE_LOCALE) continue;
    const curKeys = new Set(Object.keys(dicts[locale]));
    const missing = [...baseKeys].filter((k) => !curKeys.has(k)).sort();
    const extra = [...curKeys].filter((k) => !baseKeys.has(k)).sort();
    if (missing.length) {
      errors.push(`[${locale}] Missing ${missing.length} key(s) vs ${BASE_LOCALE}:\n    ${missing.join('\n    ')}`);
    }
    if (extra.length) {
      errors.push(`[${locale}] Extra ${extra.length} key(s) vs ${BASE_LOCALE}:\n    ${extra.join('\n    ')}`);
    }
  }

  // 2. Empty / whitespace-only checks, placeholder parity, and script checks
  for (const key of sortedKeys) {
    const baseVal = dicts[BASE_LOCALE][key];
    const baseVars = typeof baseVal === 'string' ? extractPlaceholders(baseVal) : null;

    for (const locale of LOCALES) {
      if (!(key in dicts[locale])) continue;
      const val = dicts[locale][key];

      if (val.trim().length === 0) {
        errors.push(`[${locale}] Empty/whitespace value at "${key}"`);
        continue;
      }

      if (hasUnbalancedBraces(val)) {
        errors.push(`[${locale}] Unbalanced braces at "${key}": ${JSON.stringify(val)}`);
      }

      if (baseVars) {
        const curVars = extractPlaceholders(val);
        const missingVars = [...baseVars].filter((v) => !curVars.has(v)).sort();
        const extraVars = [...curVars].filter((v) => !baseVars.has(v)).sort();
        if (missingVars.length || extraVars.length) {
          const parts = [];
          if (missingVars.length) parts.push(`missing {${missingVars.join('}, {')}}`);
          if (extraVars.length) parts.push(`extra {${extraVars.join('}, {')}}`);
          errors.push(
            `[${locale}] Placeholder mismatch at "${key}" (${parts.join('; ')}); ` +
              `${BASE_LOCALE}=[${[...baseVars].sort().join(', ')}], ${locale}=[${[...curVars].sort().join(', ')}]`
          );
        }
      }

      if (locale === 'en') {
        let cleaned = val;
        for (const allowed of EN_CJK_WHITELIST) {
          cleaned = cleaned.split(allowed).join('');
        }
        const matches = cleaned.match(EN_FORBIDDEN_RE);
        if (matches) {
          const unique = [...new Set(matches)].join('');
          errors.push(`[en] Forbidden CJK/Kana/Hangul/CJK-punct "${unique}" at "${key}": ${JSON.stringify(val)}`);
        }
      } else if (locale === 'zh-TW') {
        const bad = findChars(val, ZH_TW_SIMPLIFIED_ONLY);
        if (bad.length) {
          errors.push(`[zh-TW] Simplified-only char(s) "${bad.join('')}" at "${key}": ${JSON.stringify(val)}`);
        }
      } else if (locale === 'ja') {
        const bad = findChars(val, JA_SIMPLIFIED_ONLY);
        if (bad.length) {
          errors.push(`[ja] PRC-Simplified-only char(s) "${bad.join('')}" at "${key}": ${JSON.stringify(val)}`);
        }
      }
    }
  }

  // Include dynamic business messages, even if the same key is missing from all locales.
  const required = new Set();
  const java = resolve(__dirname, '../../src/main/java');
  for (const file of readdirSync(java, { recursive: true }).filter(f => f.endsWith('.java'))) {
    const src = readFileSync(resolve(java, file), 'utf8');
    for (const [, code] of src.matchAll(/(?:ApiException\.\w+\(|new ApiException\([^,]+,|throwBadRequest\(|warnings\.add\(|build\(HttpStatus\.\w+,)\s*"([A-Z0-9_]+)"/g)) {
      required.add('errors.codes.' + code);
    }
    if (file.endsWith('DraftService.java') || file.endsWith('ApiExceptionHandler.java')) {
      for (const [, code] of src.matchAll(/(?:return |-> )"((?:DRAFT|FIELD)_[A-Z_]+)"/g)) required.add('errors.codes.' + code);
    }
  }
  const root = resolve(__dirname, '../src');
  for (const file of readdirSync(root, { recursive: true }).filter(f => /\.(vue|ts)$/.test(f))) {
    const src = readFileSync(resolve(root, file), 'utf8');
    for (const [, key] of src.matchAll(/['"]((?:audit|labels|errors\.codes)\.[\w.]*\w)['"]/g)) required.add(key);
    if (file.endsWith('api/types.ts') || file.endsWith('api\\types.ts')) {
      const prefixes = { BrRoomStatus: 'brRoomStatus', BrGameStatus: 'brGameStatus', BrPlayerStatus: 'brPlayerStatus', PrelimStageStatus: 'prelimStatus' };
      for (const [, name, values] of src.matchAll(/^export type (\w+) = (.*)$/gm)) {
        if (prefixes[name]) for (const [, value] of values.matchAll(/'(\w+)'/g)) required.add('labels.' + prefixes[name] + '.' + value);
      }
    }
  }
  for (const locale of LOCALES) {
    for (const key of required) if (!dicts[locale][key]) errors.push('[' + locale + '] Missing contract key ' + key);
  }
  console.log('Checked ' + required.size + ' contract keys.');
  reportAndExit(errors);
}

function reportAndExit(errors) {
  if (errors.length === 0) {
    console.log('i18n check passed.');
    process.exit(0);
  }
  console.error(`\ni18n check failed with ${errors.length} issue(s):`);
  for (const e of errors) {
    console.error(`  - ${e}`);
  }
  process.exit(1);
}

main();
