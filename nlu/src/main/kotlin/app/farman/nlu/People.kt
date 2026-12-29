package app.farman.nlu

/** Tells "علی و مریم" (two people) from "شرکت آب و فاضلاب" (one name with "و" in it). */
internal object People {
    val firstNames = Lexicon.w(
        "علی محمد حسین حسن رضا مهدی امیر امیرحسین امیرعلی امیررضا امیرمحمد محمدرضا محمدعلی محمدحسین محمدمهدی علیرضا حمیدرضا " +
            "غلامرضا عبدالله ابوالفضل عباس اکبر اصغر احمد محمود حمید مجید سعید وحید مسعود منصور ناصر نادر کاظم قاسم جواد هادی " +
            "مرتضی مصطفی مجتبی ابراهیم اسماعیل یوسف یعقوب موسی عیسی داوود داود سلیمان ایوب یونس الیاس صادق جعفر باقر طاهر طاها " +
            "یاسین یاسر سجاد میلاد فرهاد بهزاد بهنام بهرام بهروز بهمن بابک کامران کامبیز کوروش کیوان کیان کیارش کسری کاوه آرش " +
            "آرمان آرمین آرین آریا آرتین آرتا آراد آرشام سام سامان سامیار سینا سپهر سهراب سهیل سیاوش سیامک سیروس شاهین شایان " +
            "شهاب شهرام شهریار شهروز شروین فرزاد فرزین فرشاد فرشید فریدون فریبرز فرید فرامرز پویا پوریا پارسا پدرام پرهام " +
            "پیمان پژمان پیروز پرویز ایمان امید احسان اشکان افشین اردلان اردشیر ایرج ایلیا جمشید جلال جمال جهانگیر خسرو داریوش " +
            "دانیال رامین رامتین رامبد رسول رحیم رحمان روزبه رستم سروش ساسان ستار صمد طوفان عرفان عماد علیاکبر غلام فاضل کریم " +
            "کمال مانی مازیار ماهان متین محسن معین منوچهر مهران مهرداد مهیار میثم میعاد نوید نیما نریمان هاشم هومن هوشنگ همایون " +
            "یزدان یحیی حافظ حامد حبیب حشمت خلیل بنیامین بردیا برنا آیدین آیهان رادین رایان روهام سالار شاهرخ شهرزاد " +
            "فاطمه زهرا مریم زینب معصومه سکینه رقیه خدیجه کبری صغری طاهره طیبه مرضیه راضیه حمیده سعیده مجیده وحیده فریده " +
            "فرزانه فریبا فرشته فرناز فرنوش فهیمه سارا سمیرا سمیه سمانه سپیده ستاره سحر سوسن سودابه سولماز سونیا سیما شیما شیوا " +
            "شیرین شادی شبنم شهلا شهناز شهین شقایق شکوفه شراره شیدا الهام الهه السا المیرا الناز الینا آتنا آتوسا آرزو آزاده " +
            "آزیتا آناهیتا آنیتا آیدا آیناز آوا آذر آمنه اکرم اعظم اشرف افسانه افسون افروز انیس پریسا پرستو پروین پروانه " +
            "پریا پرنیان پگاه پوران ترانه تینا تارا ثریا ثنا حدیث حدیثه حانیه حلما حنا دنیا درسا دلارام رعنا رها رویا ریحانه " +
            "ریما روشنک رکسانا ژاله ژیلا ژینا سوگند سوگل ساناز سایه صبا صدف صبورا طناز عاطفه عسل غزل غزاله فائزه فاطیما کتایون " +
            "کیمیا کیانا کوثر گلناز گلی گیتی گیسو لاله لادن لیلا لیلی لیدا ماندانا مانا ماهرخ محبوبه محدثه مهسا مهتاب مهناز مهین مهشید " +
            "مهدیه مهرنوش مهری مینا میترا منیژه منصوره مونا ملیکا ملینا مبینا مائده مژگان مژده مرجان نازنین نازی نادیا ناهید " +
            "نجمه ندا نرگس نسرین نسترن نسیم نغمه نفیسه نگار نگین نوشین نیلوفر نیکی نیوشا نیکا هانیه هدیه هدی هستی هلیا هما هنگامه " +
            "یاسمن یاسمین یکتا یگانه یلدا بهاره بهار بیتا بنفشه باران بهناز بیژن",
    )
    private val surnames = Lexicon.w(
        "رضایی احمدی محمدی کریمی حسینی موسوی جعفری صادقی مرادی رحیمی حیدری اکبری قاسمی کاظمی نوری ابراهیمی هاشمی رستمی " +
            "صالحی امینی عباسی اسدی اسماعیلی یوسفی نظری زارعی سلیمانی فتحی شریفی باقری طاهری میرزایی حسنزاده",
    )

    /** Shops, offices and goods: a name that starts with one of these may well hold a "و". */
    private val places = Lexicon.w(
        "شرکت مغازه فروشگاه سوپر سوپرمارکت املاک رستوران بانک اداره دفتر آژانس کافه آرایشگاه سالن کلینیک درمانگاه بیمارستان " +
            "داروخانه مدرسه دانشگاه آموزشگاه کارخانه کارگاه تعمیرگاه نمایشگاه انتشارات چاپ گروه موسسه سازمان مرکز باشگاه هتل " +
            "نونوایی نانوایی قنادی قصابی میوه لوازم ابزار آهن رنگ چوب آب برق گاز پوشاک کیف کفش گل نان پست کتاب خدمات تاسیسات",
    )
    /** "مادر علی و رضا" may be one woman. */
    private val parents = Lexicon.w("مامان مادر بابا پدر خواهر برادر دختر پسر همسر")
    private val successors = Lexicon.w("پسران برادران شرکا فرزندان")

    private fun isPerson(words: List<Token>): Boolean {
        val first = words[0].key
        return first in firstNames || first in Lexicon.kin || first in Lexicon.titles && words.size > 1 ||
            first in surnames && words.size == 1
    }

    /** Whether the word at [at] belongs to the name from [from] although it also means something else ("نگین", "هستی"). */
    fun isNamePart(keys: List<String>, from: Int, at: Int): Boolean {
        val joined = at > from && keys[at - 1] == "و"
        return keys[at] in firstNames && (at == from || joined || keys[at - 1] in Lexicon.kin || keys[at - 1] in Lexicon.titles) ||
            keys[at] == "ماه" && joined && keys[from] in places
    }

    /** The names in [span], or null when it cannot be told whether they are one or several. */
    fun split(span: List<Token>): List<List<Token>>? {
        val pieces = ArrayList<List<Token>>()
        var from = 0
        for (i in 0..span.size) {
            val and = i < span.size && span[i].key == "و"
            if (i < span.size && !and && !(i > from && span[i].afterBreak)) continue
            if (i > from) pieces += span.subList(from, i)
            from = if (and) i + 1 else i
        }
        if (span.none { it.key == "و" }) {
            // A recogniser's comma alone proves nothing: "علی، رضا" may be one man.
            val several = pieces.size > 1 && pieces.all { isPerson(it) && it[0].key !in surnames }
            return if (several) null else listOf(span)
        }
        val relatives = (1..pieces.lastIndex).any {
            pieces[it - 1].size > 1 && pieces[it - 1][0].key in parents && pieces[it][0].key in firstNames
        }
        return when {
            relatives -> null
            pieces.all(::isPerson) -> pieces
            pieces.last().singleOrNull()?.key in successors -> listOf(span)
            pieces[0][0].key in places && pieces.drop(1).none(::isPerson) -> listOf(span)
            else -> null
        }
    }
}
