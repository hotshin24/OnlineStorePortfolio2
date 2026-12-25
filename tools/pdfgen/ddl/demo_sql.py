# 로컬 화면용 데모 데이터 SQL (구현 결정 IM-337 A, IM-338 A, IM-344 A). 백엔드 테스트 데이터(afterMigrate.sql)와 따로 둔다.
#   - 테스트 데이터에서 기준 행(회원·관리자·브랜드·시즌·컬러·관리 분류·창고 로케이션·PG 설정·재고 등급 기준)만 가져오고,
#     상품·주문·결제·배송·재고 거래 행은 넣지 않는다.
#   - 상품은 시안 jw-anderson 이미지에서 고른 스타일을 영문 이름으로 새로 만든다 (브랜드는 MONOWAVE, 시안 브랜드 이름은 쓰지 않음).
#   - 회원·관리자의 암호문·해시·비밀번호는 여기서 만들 수 없어(.env 키) 백엔드 ./gradlew demoSeed가 SQL을 넣은 뒤 덮어쓴다.
# 출력: db/demo/demo.sql (시드 V13 뒤, 빈 DB에 한 번). 이미지 목록: db/demo/demo_images.tsv (원본 파일 이름 → 저장소 상대 경로)
# 실행: python3 tools/pdfgen/ddl/demo_sql.py db/demo
import copy, html, json, os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import seed as SEED
import testdata_sql as TSQL
import demo_crop as DC
import demo_story as DS  # 카드 썸네일 자르기·제품 컷 고르기 (IM-364 A, IM-365 A)

# ---------------------------------------------------------------- 고른 스타일
# (시안 이름 접두어, 시안 스타일 이름, 영문 상품명, 관리 분류 경로, 성별, 판매가, 컬러 최대 수)
STYLES = [
 ('mens', 'ChelseaLoaferBoots', 'Chelsea Loafer Boots', 'SHOES/BOOTS/ANKLE', 'MALE', 790000, 3),
 ('mens', 'CircularTshirt', 'Circular T-Shirt', 'TOP/TSHIRT/SHORT_SLV', 'MALE', 120000, 3),
 ('mens', 'CloseToeSlides', 'Closed-Toe Slides', 'SHOES/SANDALS/SLIPPER', 'MALE', 290000, 3),
 ('mens', 'ContrastCollarSweatshirt', 'Contrast Collar Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'MALE', 390000, 2),
 ('mens', 'ContrastStripedCrewNeckJumper', 'Contrast Striped Crew Neck Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 520000, 2),
 ('mens', 'CuffedSweatpants', 'Cuffed Sweatpants', 'BOTTOM/PANTS/JOGGER', 'MALE', 320000, 3),
 ('mens', 'DrawstringShorts', 'Drawstring Shorts', 'BOTTOM/PANTS/SHORTS', 'MALE', 260000, 2),
 ('mens', 'FrontZipHoodie', 'Front Zip Hoodie', 'TOP/SWEAT/HOODIE', 'MALE', 450000, 3),
 ('mens', 'GradientCheckeredShirt', 'Gradient Checkered Shirt', 'TOP/SHIRT/SHIRT', 'MALE', 380000, 2),
 ('mens', 'KnittedStripedRugbyPoloTop', 'Knitted Striped Rugby Polo', 'TOP/KNIT/PULLOVER', 'MALE', 490000, 3),
 ('mens', 'LoaferMoccasins', 'Loafer Moccasins', 'SHOES/FORMAL/LOAFER', 'MALE', 690000, 2),
 ('mens', 'OversizedDenimShirt', 'Oversized Denim Shirt', 'TOP/SHIRT/SHIRT', 'MALE', 410000, 3),
 ('mens', 'PatchPocketJacket', 'Patch Pocket Jacket', 'OUTER/JACKET/BLOUSON', 'MALE', 980000, 2),
 ('mens', 'RibVest', 'Rib Vest', 'TOP/TSHIRT/SLEEVELESS', 'MALE', 150000, 2),
 ('mens', 'RibbonAnchorTShirt', 'Ribbon Anchor T-Shirt', 'TOP/TSHIRT/SHORT_SLV', 'MALE', 160000, 3),
 ('mens', 'SleeveEmbroideredCrewNeckJumper', 'Sleeve Embroidered Crew Neck Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 560000, 3),
 ('mens', 'StraightLegDenimJeans', 'Straight Leg Denim Jeans', 'BOTTOM/DENIM/STRAIGHT', 'MALE', 390000, 2),
 ('mens', 'StraightLegTrousers', 'Straight Leg Trousers', 'BOTTOM/PANTS/SLACKS', 'MALE', 450000, 3),
 ('mens', 'TwistedWorkwearJeans', 'Twisted Workwear Jeans', 'BOTTOM/DENIM/WIDE_DENIM', 'MALE', 420000, 4),
 ('mens', 'VNeckCardigan', 'V-Neck Cardigan', 'TOP/KNIT/CARDIGAN', 'MALE', 590000, 2),
 ('mens', 'WideSleeveBlazer', 'Wide Sleeve Blazer', 'OUTER/JACKET/BLAZER', 'MALE', 1290000, 2),
 ('womens', 'BeadedSleeveMidiDress', 'Beaded Sleeve Midi Dress', 'DRESS/ONEPIECE/MIDI', 'FEMALE', 1450000, 2),
 ('womens', 'CableKnitTankTop', 'Cable Knit Tank Top', 'TOP/TSHIRT/SLEEVELESS', 'FEMALE', 290000, 2),
 ('womens', 'CroppedSilkTwillShirt', 'Cropped Silk Twill Shirt', 'TOP/SHIRT/BLOUSE', 'FEMALE', 690000, 2),
 ('womens', 'CurvedHemCroppedBikerJacket', 'Curved Hem Cropped Biker Jacket', 'OUTER/JACKET/LEATHER', 'FEMALE', 1890000, 2),
 ('womens', 'CurvedHemHoodie', 'Curved Hem Hoodie', 'TOP/SWEAT/HOODIE', 'FEMALE', 450000, 2),
 ('womens', 'FittedWaistTailoredJacket', 'Fitted Waist Tailored Jacket', 'OUTER/JACKET/BLAZER', 'FEMALE', 1350000, 3),
 ('womens', 'FoldOverTrousers', 'Fold Over Trousers', 'BOTTOM/PANTS/WIDE_PANTS', 'FEMALE', 590000, 2),
 ('womens', 'HemKnotDress', 'Hem Knot Dress', 'DRESS/ONEPIECE/MINI', 'FEMALE', 420000, 2),
 ('womens', 'KnittedPointelleCamiTop', 'Knitted Pointelle Cami Top', 'TOP/TSHIRT/SLEEVELESS', 'FEMALE', 260000, 3),
 ('womens', 'KnottedWaistLonglineDress', 'Knotted Waist Longline Dress', 'DRESS/ONEPIECE/LONG', 'FEMALE', 520000, 3),
 ('womens', 'LoaferMuleHeeledSandal', 'Loafer Mule Heeled Sandal', 'SHOES/SANDALS/MULE', 'FEMALE', 750000, 3),
 ('womens', 'LongSleeveCrewNecklineTop', 'Long Sleeve Crew Neck Top', 'TOP/TSHIRT/LONG_SLV', 'FEMALE', 180000, 3),
 ('womens', 'LonglineWrapFrontCoat', 'Longline Wrap Front Coat', 'OUTER/COAT/SINGLE', 'FEMALE', 1990000, 2),
 ('womens', 'RuffleBallerinaFlats', 'Ruffle Ballerina Flats', 'SHOES/FORMAL/PUMPS', 'FEMALE', 620000, 3),
 ('womens', 'RuffleBoots', 'Ruffle Boots', 'SHOES/BOOTS/LONG', 'FEMALE', 990000, 2),
 ('womens', 'SleeveTieWaistedJumper', 'Sleeve Tie Waisted Jumper', 'TOP/KNIT/PULLOVER', 'FEMALE', 540000, 3),
 ('womens', 'StraightLegJeans', 'Straight Leg Jeans', 'BOTTOM/DENIM/STRAIGHT', 'FEMALE', 390000, 4),
 ('womens', 'TuxedoDrapeSilkDress', 'Tuxedo Drape Silk Dress', 'DRESS/ONEPIECE/LONG', 'FEMALE', 1690000, 2),
 ('bags', 'LargeAnchorCanvasAndLeatherTote', 'Large Anchor Canvas and Leather Tote', 'BAG/TOTE/TOTE', 'UNISEX', 790000, 3),
 ('bags', 'LoaferBag', 'Loafer Bag', 'BAG/SHOULDER/SHOULDER', 'FEMALE', 1450000, 10),
 ('bags', 'MediumTwisterBag', 'Medium Twister Bag', 'BAG/SHOULDER/SHOULDER', 'FEMALE', 1890000, 3),
 ('bags', 'MessengerLoaferBag', 'Messenger Loafer Bag', 'BAG/SHOULDER/CROSS', 'UNISEX', 1350000, 3),
 ('bags', 'SmallAnchorCanvasAndLeatherTote', 'Small Anchor Canvas and Leather Tote', 'BAG/TOTE/TOTE', 'UNISEX', 590000, 3),
 ('acc', 'CheckeredLogoScarf', 'Checkered Scarf', 'ACC/SCARF/SCARF', 'UNISEX', 290000, 3),
 ('acc', 'KnottedBeanieHat', 'Knotted Beanie', 'ACC/HAT/BEANIE', 'UNISEX', 190000, 2),
 ('acc', 'StripedBeanieHat', 'Striped Beanie', 'ACC/HAT/BEANIE', 'UNISEX', 170000, 2),
 ('acc', 'StripedScarf', 'Striped Scarf', 'ACC/SCARF/MUFFLER', 'UNISEX', 270000, 2),
 ('acc', 'WaxedCottonBaseballCap', 'Waxed Cotton Baseball Cap', 'ACC/HAT/BALL_CAP', 'UNISEX', 180000, 3),
]
# 2026-12-20 사용자 "여기 있는거 다 올리라고.." (시안 images 폴더의 상품 전부, 주얼리·선글라스·지갑 17개는 맞는 분류가 없어 뺌, 답 C).
# 기존 49개 뒤에 이어 붙여 기존 품번·세트 품번(MW26FWTS107)을 지킨다. 이름에 실제 브랜드(JW Anderson·Moncler·Pringle)와 모욕적인 단어는 쓰지 않는다.
ORIG_STYLES = len(STYLES)
# 사진에 모욕적인 단어가 찍힌 상품은 판매 중지로 두어 고객 화면 어디에도 나오지 않게 한다 (2026-12-24 사용자 결정). 행과 사진은 지우지 않고, 저장되는 파일 이름에서는 그 단어를 뺀다
HIDDEN_STYLES = {'Anonymous Slogan Jumper'}
def file_nm(f): return re.sub(r'(?i)faggots', 'Slogan', os.path.basename(f))
STYLES += [
 ('acc', 'FourWayFastenedScarf', 'Four Way Fastened Scarf', 'ACC/SCARF/SCARF', 'UNISEX', 320000, 9),
 ('acc', 'WinnerFootballKnittedScarf', 'Winner Football Knitted Scarf', 'ACC/SCARF/MUFFLER', 'UNISEX', 260000, 9),
 ('acc', 'WoollenTrimStripedHat', 'Woollen Trim Striped Hat', 'ACC/HAT/BEANIE', 'UNISEX', 190000, 9),
 ('bags', 'LoaferCabasBag', 'Loafer Cabas Bag', 'BAG/TOTE/TOTE', 'FEMALE', 1590000, 9),
 ('bags', 'SmallLoaferBag', 'Small Loafer Bag', 'BAG/SHOULDER/SHOULDER', 'FEMALE', 1190000, 9),
 ('bags', 'SmallMessengerLoaferBag', 'Small Messenger Loafer Bag', 'BAG/SHOULDER/CROSS', 'UNISEX', 1090000, 9),
 ('bags', 'SmallTwisterBag', 'Small Twister Bag', 'BAG/SHOULDER/SHOULDER', 'FEMALE', 1490000, 9),
 ('bags', 'StretchAnchorCanvasAndLeatherTote', 'Stretch Anchor Canvas and Leather Tote', 'BAG/TOTE/TOTE', 'UNISEX', 690000, 9),
 ('mens', 'AnonymousFaggotsJumper', 'Anonymous Slogan Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 590000, 9),
 ('mens', 'AnonymousLoversSweatshirt', 'Anonymous Lovers Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'MALE', 390000, 9),
 ('mens', 'AnonymousTradeSweatshirt', 'Anonymous Trade Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'MALE', 390000, 9),
 ('mens', 'ArtClubRugbyPoloTop', 'Art Club Rugby Polo', 'TOP/TSHIRT/LONG_SLV', 'MALE', 420000, 9),
 ('mens', 'ButtonedSleeveBretonJumper', 'Buttoned Sleeve Breton Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 560000, 9),
 ('mens', 'CableKnitJumper', 'Cable Knit Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 620000, 9),
 ('mens', 'ClassicDressShirt', 'Classic Dress Shirt', 'TOP/SHIRT/SHIRT', 'MALE', 360000, 9),
 ('mens', 'ClassicShirt', 'Classic Shirt', 'TOP/SHIRT/SHIRT', 'MALE', 340000, 9),
 ('mens', 'ContrastCollarDressShirt', 'Contrast Collar Dress Shirt', 'TOP/SHIRT/SHIRT', 'MALE', 380000, 9),
 ('mens', 'CorduroyCollarDenimJacket', 'Corduroy Collar Denim Jacket', 'OUTER/JACKET/DENIM_JK', 'MALE', 790000, 9),
 ('mens', 'CroppedHoodedCoat', 'Cropped Hooded Coat', 'OUTER/COAT/SINGLE', 'MALE', 1690000, 9),
 ('mens', 'CurvedHemCroppedJacket', 'Curved Hem Cropped Jacket', 'OUTER/JACKET/CROPPED', 'MALE', 1190000, 9),
 ('mens', 'DamaskWovenShorts', 'Damask Woven Shorts', 'BOTTOM/PANTS/SHORTS', 'MALE', 320000, 9),
 ('mens', 'DoubleBreastedCoat', 'Double Breasted Coat', 'OUTER/COAT/DOUBLE', 'MALE', 2190000, 9),
 ('mens', 'DoubleBreastedFormalCoat', 'Double Breasted Formal Coat', 'OUTER/COAT/DOUBLE', 'MALE', 2390000, 9),
 ('mens', 'DoubleFacedFiremanJacket', 'Double Faced Fireman Jacket', 'OUTER/JACKET/BLOUSON', 'MALE', 1490000, 9),
 ('mens', 'DressShirt', 'Dress Shirt', 'TOP/SHIRT/SHIRT', 'MALE', 340000, 9),
 ('mens', 'EchoesSweatshirt', 'Echoes Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'MALE', 380000, 9),
 ('mens', 'EchoesTShirt', 'Echoes T-Shirt', 'TOP/TSHIRT/SHORT_SLV', 'MALE', 160000, 9),
 ('mens', 'FairislePigJumper', 'Fairisle Pig Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 690000, 9),
 ('mens', 'FittedTuxedoJacket', 'Fitted Tuxedo Jacket', 'OUTER/JACKET/BLAZER', 'MALE', 1590000, 9),
 ('mens', 'HoodedBomberJacket', 'Hooded Bomber Jacket', 'OUTER/JACKET/BLOUSON', 'MALE', 1290000, 9),
 ('mens', 'HousePoloCardigan', 'House Polo Cardigan', 'TOP/KNIT/CARDIGAN', 'MALE', 620000, 9),
 ('mens', 'JwAndersonMonclerPlaidPufferJacket', 'Plaid Puffer Jacket', 'OUTER/JUMPER/PADDING', 'MALE', 2490000, 9),
 ('mens', 'JwAndersonPringleArgyleCrewneckJumper', 'Argyle Crew Neck Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 790000, 9),
 ('mens', 'JwAndersonPringleArgylePoloTop', 'Argyle Knitted Polo', 'TOP/KNIT/PULLOVER', 'MALE', 690000, 9),
 ('mens', 'JwAndersonPringleTurtleNeckArgyleJumper', 'Argyle Turtle Neck Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 820000, 9),
 ('mens', 'Kilt', 'Kilt', 'BOTTOM/SKIRT/MIDI', 'MALE', 690000, 9),
 ('mens', 'KnittedStripedJumperTop', 'Knitted Striped Jumper Top', 'TOP/KNIT/PULLOVER', 'MALE', 520000, 9),
 ('mens', 'KnottedSleeveTShirt', 'Knotted Sleeve T-Shirt', 'TOP/TSHIRT/SHORT_SLV', 'MALE', 180000, 9),
 ('mens', 'LinenShorts', 'Linen Shorts', 'BOTTOM/PANTS/SHORTS', 'MALE', 290000, 9),
 ('mens', 'PleatedFrontTuxedoShirt', 'Pleated Front Tuxedo Shirt', 'TOP/SHIRT/SHIRT', 'MALE', 420000, 9),
 ('mens', 'RibbonAnchorSweatshirt', 'Ribbon Anchor Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'MALE', 390000, 9),
 ('mens', 'ShearlingAviatorJacket', 'Shearling Aviator Jacket', 'OUTER/JACKET/LEATHER', 'MALE', 3490000, 9),
 ('mens', 'ShrunkenPoloJumper', 'Shrunken Polo Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 520000, 9),
 ('mens', 'SinglePleatTrousers', 'Single Pleat Trousers', 'BOTTOM/PANTS/SLACKS', 'MALE', 490000, 9),
 ('mens', 'SlipperMules', 'Slipper Mules', 'SHOES/SANDALS/SLIPPER', 'MALE', 390000, 9),
 ('mens', 'StraightLegJeans', 'Straight Leg Jeans', 'BOTTOM/DENIM/STRAIGHT', 'MALE', 390000, 9),
 ('mens', 'SuperSpeedRugbyPoloTop', 'Super Speed Rugby Polo', 'TOP/TSHIRT/LONG_SLV', 'MALE', 420000, 9),
 ('mens', 'SuperSuperRugbyPoloTop', 'Super Super Rugby Polo', 'TOP/TSHIRT/LONG_SLV', 'MALE', 420000, 9),
 ('mens', 'TailoredTuxedoTrousers', 'Tailored Tuxedo Trousers', 'BOTTOM/PANTS/SLACKS', 'MALE', 590000, 9),
 ('mens', 'TheStartSweatshirt', 'The Start Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'MALE', 380000, 9),
 ('mens', 'TurtleneckJumper', 'Turtleneck Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 490000, 9),
 ('mens', 'TwistedPatchPocketShorts', 'Twisted Patch Pocket Shorts', 'BOTTOM/PANTS/SHORTS', 'MALE', 340000, 9),
 ('mens', 'TwistedWorkwearDenimJeans', 'Twisted Workwear Denim Jeans', 'BOTTOM/DENIM/WIDE_DENIM', 'MALE', 450000, 9),
 ('mens', 'VNeckCashmereJumper', 'V-Neck Cashmere Jumper', 'TOP/KNIT/PULLOVER', 'MALE', 890000, 9),
 ('mens', 'ZipFrontPrintHoodie', 'Zip Front Print Hoodie', 'TOP/SWEAT/HOODIE', 'MALE', 480000, 9),
 ('womens', 'AnonymousFaggotsJumper', 'Anonymous Slogan Jumper', 'TOP/KNIT/PULLOVER', 'FEMALE', 590000, 9),
 ('womens', 'AnonymousLoversSweatshirt', 'Anonymous Lovers Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'FEMALE', 390000, 9),
 ('womens', 'AnonymousTradeSweatshirt', 'Anonymous Trade Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'FEMALE', 390000, 9),
 ('womens', 'AsymmetricDrapedShirt', 'Asymmetric Draped Shirt', 'TOP/SHIRT/BLOUSE', 'FEMALE', 590000, 9),
 ('womens', 'AsymmetricDrapedSkirt', 'Asymmetric Draped Skirt', 'BOTTOM/SKIRT/MIDI', 'FEMALE', 620000, 9),
 ('womens', 'ChelseaLoaferBoots', 'Chelsea Loafer Boots', 'SHOES/BOOTS/ANKLE', 'FEMALE', 790000, 9),
 ('womens', 'ClassicDressShirt', 'Classic Dress Shirt', 'TOP/SHIRT/BLOUSE', 'FEMALE', 360000, 9),
 ('womens', 'ContrastCollarSweatshirt', 'Contrast Collar Sweatshirt', 'TOP/SWEAT/SWEATSHIRT', 'FEMALE', 390000, 9),
 ('womens', 'CorduroyCollarDenimJacket', 'Corduroy Collar Denim Jacket', 'OUTER/JACKET/DENIM_JK', 'FEMALE', 790000, 9),
 ('womens', 'CroppedHoodedCoat', 'Cropped Hooded Coat', 'OUTER/COAT/SINGLE', 'FEMALE', 1690000, 9),
 ('womens', 'DrapedSkirtMidiDress', 'Draped Skirt Midi Dress', 'DRESS/ONEPIECE/MIDI', 'FEMALE', 1290000, 9),
 ('womens', 'EmbellishedMiniShiftDress', 'Embellished Mini Shift Dress', 'DRESS/ONEPIECE/MINI', 'FEMALE', 1590000, 9),
 ('womens', 'FittedTuxedoJacket', 'Fitted Tuxedo Jacket', 'OUTER/JACKET/BLAZER', 'FEMALE', 1590000, 9),
 ('womens', 'HemKnotTankTop', 'Hem Knot Tank Top', 'TOP/TSHIRT/SLEEVELESS', 'FEMALE', 220000, 9),
 ('womens', 'JwAndersonMonclerStripedPufferJacket', 'Striped Puffer Jacket', 'OUTER/JUMPER/PADDING', 'FEMALE', 2490000, 9),
 ('womens', 'JwAndersonPringleArgyleCrewneckJumper', 'Argyle Crew Neck Jumper', 'TOP/KNIT/PULLOVER', 'FEMALE', 790000, 9),
 ('womens', 'JwAndersonPringleFloralCrewNeckJumper', 'Floral Crew Neck Jumper', 'TOP/KNIT/PULLOVER', 'FEMALE', 790000, 9),
 ('womens', 'JwAndersonPringleKnittedArgylePoloTop', 'Argyle Knitted Polo', 'TOP/KNIT/PULLOVER', 'FEMALE', 690000, 9),
 ('womens', 'JwAndersonPringleTurtleNeckArgyleJumper', 'Argyle Turtle Neck Jumper', 'TOP/KNIT/PULLOVER', 'FEMALE', 820000, 9),
 ('womens', 'Kilt', 'Kilt', 'BOTTOM/SKIRT/MIDI', 'FEMALE', 690000, 9),
 ('womens', 'KnittedPointelleFittedShorts', 'Knitted Pointelle Fitted Shorts', 'BOTTOM/PANTS/SHORTS', 'FEMALE', 260000, 9),
 ('womens', 'KnittedPointelleLeggings', 'Knitted Pointelle Leggings', 'BOTTOM/PANTS/JOGGER', 'FEMALE', 290000, 9),
 ('womens', 'KnittedPointelleTShirt', 'Knitted Pointelle T-Shirt', 'TOP/TSHIRT/SHORT_SLV', 'FEMALE', 240000, 9),
 ('womens', 'KnottedDetailShirtDress', 'Knotted Detail Shirt Dress', 'DRESS/ONEPIECE/MIDI', 'FEMALE', 890000, 9),
 ('womens', 'KnottedDetailSilkShirtDress', 'Knotted Detail Silk Shirt Dress', 'DRESS/ONEPIECE/LONG', 'FEMALE', 1490000, 9),
 ('womens', 'KnottedSleeveTShirt', 'Knotted Sleeve T-Shirt', 'TOP/TSHIRT/SHORT_SLV', 'FEMALE', 180000, 9),
 ('womens', 'KnottedWaistCamiTop', 'Knotted Waist Cami Top', 'TOP/TSHIRT/SLEEVELESS', 'FEMALE', 260000, 9),
 ('womens', 'LoaferMuleSandal', 'Loafer Mule Sandal', 'SHOES/SANDALS/MULE', 'FEMALE', 690000, 9),
 ('womens', 'LongSleeveFairisleTop', 'Long Sleeve Fairisle Top', 'TOP/KNIT/PULLOVER', 'FEMALE', 590000, 9),
 ('womens', 'MixedLaceLonglineDress', 'Mixed Lace Longline Dress', 'DRESS/ONEPIECE/LONG', 'FEMALE', 1890000, 9),
 ('womens', 'MixedLaceLonglineSkirt', 'Mixed Lace Longline Skirt', 'BOTTOM/SKIRT/LONG', 'FEMALE', 1190000, 9),
 ('womens', 'OpenToeSlide', 'Open Toe Slide', 'SHOES/SANDALS/SLIPPER', 'FEMALE', 290000, 9),
 ('womens', 'OpenToeSlides', 'Printed Open Toe Slides', 'SHOES/SANDALS/SLIPPER', 'FEMALE', 320000, 9),
 ('womens', 'OversizedDenimShirt', 'Oversized Denim Shirt', 'TOP/SHIRT/SHIRT', 'FEMALE', 410000, 9),
 ('womens', 'PanelSkirt', 'Panel Skirt', 'BOTTOM/SKIRT/MIDI', 'FEMALE', 590000, 9),
 ('womens', 'ShearlingLeatherJacket', 'Shearling Leather Jacket', 'OUTER/JACKET/LEATHER', 'FEMALE', 3490000, 9),
 ('womens', 'SheerCamiVestTop', 'Sheer Cami Vest Top', 'TOP/TSHIRT/SLEEVELESS', 'FEMALE', 240000, 9),
 ('womens', 'StructuredEmbellishedDress', 'Structured Embellished Dress', 'DRESS/ONEPIECE/MIDI', 'FEMALE', 2290000, 9),
 ('womens', 'TailoredBellSleeveJacket', 'Tailored Bell Sleeve Jacket', 'OUTER/JACKET/BLAZER', 'FEMALE', 1490000, 9),
 ('womens', 'TailoredTrousers', 'Tailored Trousers', 'BOTTOM/PANTS/SLACKS', 'FEMALE', 520000, 9),
 ('womens', 'TailoredTuxedoTrousers', 'Tailored Tuxedo Trousers', 'BOTTOM/PANTS/SLACKS', 'FEMALE', 590000, 9),
 ('womens', 'TippedHemCircleSkirt', 'Tipped Hem Circle Skirt', 'BOTTOM/SKIRT/MINI', 'FEMALE', 490000, 9),
 ('womens', 'TwistedWorkwearDenimJeans', 'Twisted Workwear Denim Jeans', 'BOTTOM/DENIM/WIDE_DENIM', 'FEMALE', 450000, 9),
]
# 이 스타일들의 할인 (판매가 = 정가 × (1 − 할인율), 12-01부터. 그 전 20일은 정가로 팔아 비교 기준가가 정가)
MARKDOWN = {'CircularTshirt': 30, 'CuffedSweatpants': 20, 'RibVest': 40, 'KnottedBeanieHat': 25, 'HemKnotDress': 30,
            'CableKnitTankTop': 20, 'LoaferMoccasins': 15, 'StripedScarf': 30}
SIZES = {'TOP_SIZE': ['XS', 'S', 'M', 'L', 'XL'], 'BOTTOM_SIZE': ['S', 'M', 'L', 'XL'], 'WAIST_SIZE': ['W28', 'W30', 'W32', 'W34'],
         'SHOE_SIZE': ['S230', 'S240', 'S250', 'S260', 'S270', 'S280'], 'FREE_SIZE': ['FREE']}
# 컬러 이름 → (계열, HEX 또는 None(멀티))
COLOR_WORDS = [('Black', 'BLACK', '#111111'), ('White', 'WHITE', '#F7F5F0'), ('Ivory', 'WHITE', '#F3EEDF'), ('Ecru', 'BEIGE', '#E8DFC9'),
  ('OffWhite', 'WHITE', '#EFEBE3'), ('Natural', 'BEIGE', '#E4D8C2'), ('Beige', 'BEIGE', '#D8C7A8'), ('Biscuit', 'BEIGE', '#CDB18C'), ('Taupe', 'BROWN', '#8E7F70'),
  ('Tan', 'BROWN', '#B07B4F'), ('Cumin', 'BROWN', '#9C6B30'), ('Brown', 'BROWN', '#5C3A24'), ('ChocolateBrown', 'BROWN', '#3E2418'),
  ('Navy', 'NAVY', '#1F2A44'), ('Indigo', 'BLUE', '#2E3A6B'), ('DarkBlue', 'BLUE', '#22325C'), ('MidBlue', 'BLUE', '#5878A8'), ('MistyBlue', 'BLUE', '#9DB3CC'),
  ('AirforceBlue', 'BLUE', '#5D8AA8'), ('RoyalBlue', 'BLUE', '#2F4FB0'), ('CornflowerBlue', 'BLUE', '#6F8FD8'), ('Cobalt', 'BLUE', '#2448A0'), ('Blue', 'BLUE', '#3A62B5'),
  ('Green', 'GREEN', '#3D7A4E'), ('ForestGreen', 'GREEN', '#2E4B33'), ('HunterGreen', 'GREEN', '#355E3B'), ('Emerald', 'GREEN', '#1F8A5B'), ('Sage', 'GREEN', '#A3AE8F'),
  ('Moss', 'KHAKI', '#6B6B3A'), ('WashedGreen', 'GREEN', '#7E9478'), ('WashedTeal', 'GREEN', '#4F8A86'), ('Mint', 'GREEN', '#B8DCC6'), ('LimeGreen', 'GREEN', '#9CC14A'),
  ('Khaki', 'KHAKI', '#7A7354'), ('Red', 'RED', '#B5262C'), ('BrightRed', 'RED', '#D52A2A'), ('Burgundy', 'RED', '#6D1F2B'), ('Pink', 'PINK', '#E9A8B9'),
  ('HotPink', 'PINK', '#E0418A'), ('Bubblegum', 'PINK', '#F2A6C4'), ('Violet', 'PURPLE', '#7A5AA6'), ('Purple', 'PURPLE', '#5E3A86'),
  ('Yellow', 'YELLOW', '#EFCB3A'), ('Citrine', 'YELLOW', '#D9C23A'), ('Mustard', 'YELLOW', '#C49A26'), ('Orange', 'ORANGE', '#E8742A'), ('NeonOrange', 'ORANGE', '#FF6A1A'),
  ('BrightOrange', 'ORANGE', '#F26522'), ('Grey', 'GRAY', '#8C8C8C'), ('GreyMelange', 'GRAY', '#9A9A9A'), ('MidGreyMelange', 'GRAY', '#8F8F8F'),
  ('Charcoal', 'GRAY', '#3C3C3C'), ('CharcoalMelange', 'GRAY', '#4A4A4A'), ('OatmealMelange', 'BEIGE', '#CFC3AE'), ('DarkBrownMelange', 'BROWN', '#4B3628'),
  ('Gold', 'YELLOW', '#C8A951'), ('Silver', 'GRAY', '#BFC1C2'),
  # 사진과 대조해 한 가지 색인 것 (AI-109 A, 2026-12-24). 로고나 가는 줄무늬가 있어도 바탕이 한 색이면 그 색
  ('WashedBlack', 'BLACK', '#1B1B1D'), ('MidBlueSuede', 'BLUE', '#3F62A6'), ('SteelBlue', 'BLUE', '#4F7FA6'), ('PowderBlue', 'BLUE', '#C3D9E6'),
  ('PineGreenAlligator', 'GREEN', '#0F5A40'), ('BottleGreen', 'GREEN', '#3F5A4C'), ('BrightGreen', 'GREEN', '#0E8F54'), ('Lime', 'GREEN', '#C6D79E'),
  ('TobaccoBrown', 'BROWN', '#7A5A22'), ('ChestnutBrown', 'BROWN', '#54433B'), ('DarkKhaki', 'KHAKI', '#3E403A'),
  ('BrightYellow', 'YELLOW', '#EBC63A'), ('NeonYellow', 'YELLOW', '#D7F000'), ('NeonPink', 'PINK', '#FF3FD0')]
# 두 색 이상인 컬러: 이름에 And가 있거나, 이름은 하나여도 사진이 여러 색인 것 (넓은 줄무늬 니트, 줄무늬 모자, 아가일 니트, 꽃무늬 부츠)
MULTI_COLORS = {'Multi', 'Monochrome', 'PinkMulti', 'BeigeMelange', 'Marigold', 'SoftYellow', 'MilitaryGreen'}
_CW = {n: (f, h) for n, f, h in COLOR_WORDS}
# 메가 메뉴·카테고리 타일 이미지 (고객 화면 공통 레이아웃, 구현 IM-336 A, 고객 앱 config/site.ts navTiles·home.ts categoryTiles와 같은 파일): 대분류 경로 키 → 시안 이미지. 없는 대분류는 나중에 넣음 (사용자 2026-12-13)
EDITORIAL = {'OUTER': ['mensPatchPocketJacketInBeige_a01.webp', 'womensFittedWaistTailoredJacketInForestGreen_a01.webp'],
             'TOP': ['mensContrastStripedCrewNeckJumperInMint_a01.webp', 'womensSleeveTieWaistedJumperInCobalt_a01.webp'],
             'BOTTOM': ['mensTwistedWorkwearJeansInBrightOrange_a01.webp', 'womensFoldOverTrousersInBlack_a01.webp'],
             'SHOES': ['mensChelseaLoaferBootsInBlack_a05.webp', 'womensRuffleBallerinaFlatsInBrown_a02.webp', 'listCardSlotPage_mens_jackets_a03.webp'],
             'DRESS': ['womensKnottedWaistLonglineDressInBlack_a01.webp'],
             'BAG': ['index_category_bags_01.webp', 'listPage_bags_loafer.webp'],
             'ACC': ['index_category_acc_01.webp', 'index_category_acc_02.webp']}
# 메인 히어로·배너 이미지 (고객 02 메인, 구현 IM-354 A). 고객 앱 config/home.ts가 같은 이름을 쓴다
HOME_EDITORIAL = ['index_bg_main.webp', 'index_collaboration_japanese.webp', 'index_bag_loafer.webp',
                  # Shop by Category 타일 (고객 앱 config/home.ts categoryTiles)
                  'listCardSlotPage_womens_shoes_a01.webp', 'listPage_mens_knitwear.webp', 'listPage_mens_trousers.webp', 'listPage_womens_dresses.webp',
                  # 성별 컬렉션 두 칸 (config/home.ts collections)
                  'index_menCollection.webp', 'index_womenCollection.webp']
MATERIAL = {'Leather': 'Leather', 'Suede': 'Suede', 'Denim': 'Denim', 'Canvas': 'Canvas'}

NOW = '2026-11-01 10:00:00'
# 잘라 만든 카드 썸네일을 두는 곳 (저장소에 올리지 않음, .gitignore). demo_images.tsv에서 'thumbs/…'는 이 폴더, 나머지는 시안 images 폴더 (DemoSeed)
THUMB_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', '..', 'db', 'demo', 'thumbs')
CREATED = dict(CREATED_BY_TYPE_CD='ADMIN', CREATED_BY='7', CREATED_AT='2026-10-20 11:00:00')
# 데모 행 번호는 테스트 데이터와 겹치지 않게 큰 번호에서 시작한다 (나중에 테스트 데이터를 함께 넣어도 부딪히지 않음)
ID0 = {'STYLE': 1001, 'COLOR': 101, 'STYLE_COLOR': 2001, 'SKU': 5001, 'PRICE': 3001, 'MEDIA': 7001, 'DISPLAY': 4001, 'STOCK': 9001}
# 테스트 데이터에서 그대로 가져오는 기준 테이블 (상품·거래 행은 가져오지 않음)
KEEP = ['MBR_MEMBER', 'MBR_MEMBER_DETAIL', 'MBR_LOGIN_ACCOUNT', 'MBR_CONSENT', 'MBR_JOIN_ATTRIBUTION', 'MBR_MEMBER_GRADE_CHANGE_HIST',
        'PRD_CATEGORY', 'PRD_BRAND', 'PRD_SEASON', 'PRD_COLOR', 'SYS_EXTERNAL_VENDOR', 'PAY_PG_SETTING', 'SCM_WAREHOUSE_LOCATION', 'INV_STOCK_GRADE_STANDARD',
        'SYS_ADMIN_USER', 'SYS_ADMIN_USER_ROLE', 'SYS_ADMIN_USER_SCOPE', 'SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST']
BRAND_EN = {'MW': 'MONOWAVE', 'MWS': 'MONOWAVE STUDIO', 'MWA': 'MW ATELIER', 'MWL': 'MW LAB'}


# 관리자 주문 화면용 회원 (관리자 02 데모 주문, 사용자 지시 "a"): 테스트 데이터 회원 3(박서연)의 회원·상세·로그인 계정·동의·가입 유입 행을 본떠 만든다.
# (번호, 이름, 생년월일, 성별, 등급 ID, 가입 일시, 판매 채널). 이메일·휴대폰·CI 해시는 백엔드 demoSeed가 데모 값으로 다시 쓴다.
EXTRA_MEMBERS = [
    (6, '정하늘', '1996-02-14', 'FEMALE', 2, '2025-03-11 20:10:00', 'MOBILE_WEB'),
    (7, '오민준', '1990-08-21', 'MALE', 3, '2024-11-02 13:40:00', 'APP'),
    (8, '한소율', '1999-12-03', 'FEMALE', 1, '2026-10-28 09:05:00', 'APP'),
    (9, '윤재원', '1985-04-09', 'MALE', 4, '2023-07-19 18:22:00', 'PC'),
    (10, '서지우', '2001-06-30', 'FEMALE', 1, '2026-09-15 22:47:00', 'MOBILE_WEB'),
    (11, '강태호', '1993-01-25', 'MALE', 2, '2025-12-01 11:30:00', 'PC'),
    (12, '임하은', '1997-10-17', 'FEMALE', 3, '2024-05-08 15:55:00', 'APP'),
    (13, '조현서', '1988-03-03', 'MALE', 5, '2022-02-14 10:00:00', 'PC'),
]

# 가입 유입 경로 데모 (구현 IM-764 A): 회원 번호 → (가입 직전 UTM 출처·매체·캠페인, 첫 방문 UTM 출처·매체·캠페인, 유입 도메인). 없는 회원은 직접 유입.
# 유입 도메인은 가입 직전 UTM이 없을 때만 (정의서 설명, IM-759 A)
DEMO_ATTRIBUTION = {
    6: (('instagram', 'paid_social', '26ss_teaser'), ('naver', 'cpc', 'brand_keyword'), None),
    7: (('naver', 'cpc', 'brand_keyword'), ('naver', 'cpc', 'brand_keyword'), None),
    8: (('instagram', 'paid_social', 'winter_outer'), ('instagram', 'paid_social', 'winter_outer'), None),
    10: (None, None, 'google.com'),
    11: (('kakao', 'message', 'december_coupon'), ('naver', 'cpc', 'brand_keyword'), None),
    12: (None, ('instagram', 'paid_social', '26ss_teaser'), 'search.naver.com'),
}


# 관리자 06 창고 이동·세트 데모 (구현 IM-592 A). 부산 보관 센터 재고: 이천 재고가 넉넉한 SKU 중 BUSAN_EVERY번째마다 1행.
# 이천에서 품절인 SKU 1개에도 부산 재고를 둔다(부산 재고로 확보된 주문이 이동에 실려 오는 사례, DemoOrders.moveCases)
BUSAN_EVERY = 9
# 세트: 이미 있는 상의·하의 낱개로 만든 세트 1개. 처음에는 관리자 전용이었으나(IM-592 A) 세트·낱개 구매 링크 화면을 보이려고 고객 앱에 공개한다 (IM-906 A):
# 판매·공개 시작이 지났고 컬러 노출 Y라 백엔드의 공개 시작 배치(PRD_DISPLAY_START, 1분)가 첫 공개·판매 시작을 한다.
# 사진은 상의 첫 컬러의 썸네일·제품 컷·착용 사진을 세트 미디어로 복사하고, 구성품 미리보기는 상의·하의 썸네일을 세트 미디어로 복사해 가리킨다(PC-158 A: 세트 스타일의 미디어)
SET_NO = []
SET_STYLE = ('Crew Neck Top and Trousers Set', 'Long Sleeve Crew Neck Top', 'Fold Over Trousers', 690000, ['S', 'M', 'L'])


DEMO_SAFETY, DEMO_REORDER = 2, 4   # 데모 현재고와 "등급 없음" 기준의 안전 재고·리오더 기준

def add_busan_and_set(rows, tmpl, nxt, seq_by_item, req_init, basis_init):
    bloc = next(r for r in rows['SCM_WAREHOUSE_LOCATION'] if r['WAREHOUSE_ID'] == 2)
    iloc = next(r for r in rows['SCM_WAREHOUSE_LOCATION'] if r['WAREHOUSE_ID'] == 1)
    orig = {r['STYLE_ID'] for r in rows['PRD_STYLE'][-len(STYLES):][:ORIG_STYLES]}
    orig_sc = {c['STYLE_COLOR_ID'] for c in rows['PRD_STYLE_COLOR'] if c['STYLE_ID'] in orig}
    orig_sku = {k['SKU_ID'] for k in rows['PRD_SKU'] if k['STYLE_COLOR_ID'] in orig_sc}
    ich = [x for x in rows['INV_STOCK'] if x['SKU_ID'] in orig_sku]  # 기존 49개 상품만 (상품을 더해도 이동·세트 데모가 그대로)
    rich = [x for x in ich if x['NORMAL_QTY'] >= 14][::BUSAN_EVERY]
    sold = [x for x in ich if x['NORMAL_QTY'] == 0][3:4]
    assert len(rich) >= 12 and sold, (len(rich), len(sold))

    def stock(base, wid, loc, sku, normal, comp='SINGLE'):
        s = copy.deepcopy(base)
        s.update(STOCK_ID=nxt('STOCK'), WAREHOUSE_ID=wid, WAREHOUSE_LOCATION_ID=loc['WAREHOUSE_LOCATION_ID'], SKU_ID=sku, NORMAL_QTY=normal, SOLD_OUT_AT=None, STYLE_COMPOSITION_TYPE_CD=comp)
        rows['INV_STOCK'].append(s)

    for i, x in enumerate(rich + sold):
        stock(x, 2, bloc, x['SKU_ID'], 20 + i % 5 * 6)

    name, top_nm, bottom_nm, price, sizes = SET_STYLE
    by = {s['STYLE_NM']: s for s in rows['PRD_STYLE']}
    top, bottom = by[top_nm], by[bottom_nm]
    colors = lambda st: [c for c in rows['PRD_STYLE_COLOR'] if c['STYLE_ID'] == st['STYLE_ID']]
    style_no = SET_NO[0]  # 기존 49개 뒤에 잡아 둔 번호 (새 상품을 더해도 MW26FWTS107)
    sid, lid, pid = nxt('STYLE'), nxt('PRICE'), nxt('PRICE')
    st = copy.deepcopy(top)
    st.update(STYLE_ID=sid, STYLE_NO=style_no, STYLE_NM=name, STYLE_COMPOSITION_TYPE_CD='SET', PIECE_QTY=2, SALE_STATUS_CD='READY', FIRST_SALE_STARTED_AT=None,
              LIST_PRICE_AMT=price, CURRENT_SALE_PRICE_AMT=price, CURRENT_DISCOUNT_RT=0, LOWEST_SALE_PRICE_AMT=price, MAX_DISPLAY_DISCOUNT_RT=0,
              CURRENT_PRICE_HIST_ID=pid, SALE_START_AT='2026-11-01 10:00:00', DISPLAY_START_AT='2026-11-01 10:00:00', FIRST_DISPLAYED_AT=None,
              PRICE_CACHE_UPDATED_AT='2026-10-20 11:00:00')
    rows['PRD_STYLE'].append(st)
    ct = copy.deepcopy(next(c for c in rows['PRD_STYLE_CONTENT'] if c['STYLE_ID'] == top['STYLE_ID']))
    ct.update(STYLE_ID=sid, SUMMARY_DESC='Crew neck top and fold over trousers, packed as one set.', DESIGNER_NOTE_CN=None, STORY_JSON=None)
    rows['PRD_STYLE_CONTENT'].append(ct)
    sd = copy.deepcopy(next(c for c in rows['PRD_STYLE_SALE_DETAIL'] if c['STYLE_ID'] == top['STYLE_ID'])); sd.update(STYLE_ID=sid, BOX_SIZE_CD='MEDIUM')
    rows['PRD_STYLE_SALE_DETAIL'].append(sd)
    lr = copy.deepcopy(tmpl['LIST']); lr.update(PRICE_HIST_ID=lid, STYLE_ID=sid, LIST_PRICE_AMT=price, PRICE_CHANGE_REQUEST_ID=req_init)
    sr = copy.deepcopy(tmpl['SALE']); sr.update(PRICE_HIST_ID=pid, STYLE_ID=sid, SALE_PRICE_AMT=price, PRICE_CHANGE_REQUEST_ID=req_init)
    rows['PRD_PRICE_HIST'] += [lr, sr]
    basis_init.append({'스타일 ID': sid, '최대 할인율': 0.0, '판매가 행 ID': pid, '근거 정가 행 ID': lid, '적용 한도': 50, '한도 출처': 'STYLE_OVERRIDE', '한도 초과': 'N'})
    tc, bc = colors(top)[0], colors(bottom)[0]
    sc = copy.deepcopy(tc)
    scid = nxt('STYLE_COLOR')
    sc.update(STYLE_COLOR_ID=scid, STYLE_ID=sid, SORT_SN=1, SALE_STATUS_CD='READY', FIRST_SALE_STARTED_AT=None, FIRST_DISPLAYED_AT=None, DISPLAY_YN='Y',
              CURRENT_SALE_PRICE_AMT=price, CURRENT_PRICE_HIST_ID=pid, COMPARISON_BASE_PRICE_AMT=None, COMPARISON_PERIOD_START_AT=None, PRICE_CACHE_UPDATED_AT='2026-10-20 11:00:00')
    rows['PRD_STYLE_COLOR'].append(sc)

    def copy_media(c, types, title):
        out = []
        for m in [m for m in rows['PRD_STYLE_MEDIA'] if m['STYLE_COLOR_ID'] == c['STYLE_COLOR_ID'] and m['MEDIA_TYPE_CD'] in types]:
            x = copy.deepcopy(m)
            x.update(STYLE_MEDIA_ID=nxt('MEDIA'), STYLE_ID=sid, STYLE_COLOR_ID=scid, MEDIA_TITLE_NM=f'{title} {m["SORT_SN"]}', ALTERNATIVE_TEXT_CN=title)
            out.append(x)
        return out
    gallery = copy_media(tc, ('THUMBNAIL', 'MAIN', 'WEARING'), name)
    previews = []
    for c, nm in ((tc, top_nm), (bc, bottom_nm)):
        p = copy_media(c, ('THUMBNAIL',), nm)[:1]
        for x in p:
            x.update(MEDIA_TYPE_CD='DETAIL', SORT_SN=90 + len(previews))   # 갤러리 끝 상세 사진으로 (썸네일은 컬러마다 하나)
        previews += p
    rows['PRD_STYLE_MEDIA'] += gallery + previews
    preview = [x['STYLE_MEDIA_ID'] for x in previews] + [None, None]
    color_cd = next(c['COLOR_CD'] for c in rows['PRD_COLOR'] if c['COLOR_ID'] == sc['COLOR_ID'])
    sku_of = lambda c, size: next(k for k in rows['PRD_SKU'] if k['STYLE_COLOR_ID'] == c['STYLE_COLOR_ID'] and k['SIZE_CD'] == size)
    bsizes = [k['SIZE_CD'] for k in rows['PRD_SKU'] if k['STYLE_COLOR_ID'] == bc['STYLE_COLOR_ID']]
    rows['PRD_SET_COMPONENT'] = []
    for i, size in enumerate(sizes):
        t = sku_of(tc, size)
        b = sku_of(bc, size if size in bsizes else bsizes[min(i, len(bsizes) - 1)])
        k = copy.deepcopy(t)
        k.update(SKU_ID=nxt('SKU'), STYLE_COLOR_ID=scid, SIZE_CD=size, SKU_NO=f'{style_no}-{color_cd}-{size}', SORT_SN=i + 1, SALE_STATUS_CD='READY', FIRST_SALE_STARTED_AT=None)
        rows['PRD_SKU'].append(k)
        base = next(x for x in ich if x['NORMAL_QTY'] >= 14)
        stock(base, 1, iloc, k['SKU_ID'], 12 - 3 * i, 'SET')
        common = dict(SET_SKU_ID=k['SKU_ID'], COMPONENT_QTY=1, VERIFIED_AT='2026-10-21 16:00:00', VERIFIED_BY_ADMIN_USER_ID=9, BREAKDOWN_COMPONENT_TOTAL_QTY=0,
                      REPACK_COMPONENT_TOTAL_QTY=0, COMPONENT_PURCHASE_LINK_YN='Y', SET_PURCHASE_LINK_YN='Y', **CREATED)
        rows['PRD_SET_COMPONENT'] += [
            dict(common, COMPONENT_SKU_ID=t['SKU_ID'], PIECE_SN=1, COMPONENT_ROLE_CD='TOP', COMPONENT_DISPLAY_NM='Long Sleeve Crew Neck Top', COMPONENT_PREVIEW_STYLE_MEDIA_ID=preview[0], BREAKDOWN_LABEL_ACTION_CD='KEEP_LABEL',
                 REPACK_LABEL_ACTION_CD='COVER_UNIT_BARCODE', REPACK_WORK_SORT_SN=2, REPACK_WORK_INSTRUCTION_CN='소매를 안쪽으로 3단 접어 하의 위에 올린다.'),
            dict(common, COMPONENT_SKU_ID=b['SKU_ID'], PIECE_SN=2, COMPONENT_ROLE_CD='BOTTOM', COMPONENT_DISPLAY_NM='Fold Over Trousers', COMPONENT_PREVIEW_STYLE_MEDIA_ID=preview[1], BREAKDOWN_LABEL_ACTION_CD='APPLY_UNIT_LABEL',
                 BREAKDOWN_LABEL_POSITION_CN='낱개 봉투 오른쪽 아래', REPACK_LABEL_ACTION_CD='REMOVE_UNIT_LABEL', REPACK_WORK_SORT_SN=1,
                 BREAKDOWN_WORK_INSTRUCTION_CN='세트 봉투에서 하의를 꺼내 낱개 봉투에 넣고 라벨을 붙인다.')]


# 최고 관리자 한 명 더 (22번 부탁, 2026-12-25): 쓴 사람은 승인할 수 없는 업무(기획전, 공지 등)를 데모에서 끝까지 해 보려면 두 명이 필요하다. 관리자 1의 계정, 최고 관리자 역할, 담당 범위를 본뜬다.
# 휴대폰과 비밀번호는 다른 관리자처럼 백엔드 demoSeed가 데모 값으로 다시 쓴다
SECOND_ADMIN = dict(ADMIN_USER_ID=31, LOGIN_ID='admin.second', EMPLOYEE_NO='E20200002', ADMIN_NM='한지원', MOBILE_PHONE_NUMBER_ENC='ENC(010-9000-0031)',
                    MOBILE_PHONE_NUMBER_HASH='HMAC(01090000031)', EMAIL_ENC='ENC(second@example-mall.com)', EMAIL_HASH='HMAC(second@example-mall.com)', PASSWORD_HASH='ARGON2ID(admin.second-pw)', LAST_LOGIN_AT=None)


def second_admin(rows):
    new = SECOND_ADMIN['ADMIN_USER_ID']
    assert all(r['ADMIN_USER_ID'] != new and r['LOGIN_ID'] != SECOND_ADMIN['LOGIN_ID'] for r in rows['SYS_ADMIN_USER'])
    rows['SYS_ADMIN_USER'].append(dict(copy.deepcopy(next(r for r in rows['SYS_ADMIN_USER'] if r['ADMIN_USER_ID'] == 1)), **SECOND_ADMIN))
    for t, pk in (('SYS_ADMIN_USER_ROLE', 'ADMIN_USER_ROLE_ID'), ('SYS_ADMIN_USER_SCOPE', 'ADMIN_USER_SCOPE_ID')):
        mine = [r for r in rows[t] if r['ADMIN_USER_ID'] == 1]; assert mine, t
        for i, r in enumerate(mine): rows[t].append(dict(copy.deepcopy(r), **{pk: 901 + i, 'ADMIN_USER_ID': new}))


def extra_members(rows):
    base = {t: [r for r in rows[t] if r.get('MEMBER_ID') == 3] for t in ('MBR_MEMBER', 'MBR_MEMBER_DETAIL', 'MBR_LOGIN_ACCOUNT', 'MBR_CONSENT', 'MBR_JOIN_ATTRIBUTION')}
    assert all(base.values()), '테스트 데이터 회원 3 행이 없음'
    consent_id = 1001
    for i, (mid, nm, birth, gender, grade, joined, ch) in enumerate(EXTRA_MEMBERS):
        who = dict(CREATED_BY_TYPE_CD='MEMBER', CREATED_BY=str(mid), CREATED_AT=joined)
        m = copy.deepcopy(base['MBR_MEMBER'][0])
        m.update(MEMBER_ID=mid, MEMBER_NO='M%010d' % (7300000000 + mid * 101), MEMBER_NM=nm, BIRTH_DT=birth, GRADE_ID=grade,
                 MEMBER_STATUS_CHANGED_AT=joined, JOINED_AT=joined, GRADE_APPLIED_AT='2026-11-01 03:00:00', LAST_ACTIVITY_AT='2026-12-15 21:00:00',
                 ANALYTICS_IDENTIFIER_VAL='00000000-demo-4000-8000-%012d' % mid, CI_HASH='HMAC(CI-%s)' % nm, **who)
        for k in ('UPDATED_BY_TYPE_CD', 'UPDATED_BY', 'UPDATED_AT'):
            m.pop(k, None)
        rows['MBR_MEMBER'].append(m)
        d = copy.deepcopy(base['MBR_MEMBER_DETAIL'][0])
        email, phone = 'member%d@monowave.test' % mid, '010-7000-%04d' % mid
        d.update(MEMBER_ID=mid, EMAIL_ENC='ENC(%s)' % email, EMAIL_HASH='HMAC(%s)' % email, MOBILE_PHONE_NUMBER_ENC='ENC(%s)' % phone,
                 MOBILE_PHONE_NUMBER_HASH='HMAC(%s)' % phone.replace('-', ''), MEMBER_NAME_BIRTH_DATE_HASH='HMAC(%s|%s)' % (nm, birth.replace('-', '')),
                 MEMBER_NAME_MOBILE_PHONE_NUMBER_LAST_FOUR_DIGITS_HASH='HMAC(%s|%04d)' % (nm, mid), BIRTH_MONTH_DAY_VAL=birth[5:7] + birth[8:10], GENDER_CD=gender,
                 DEFAULT_DELIVERY_ADDRESS_ID=None, LAST_LOGIN_AT='2026-12-15 21:00:00', LAST_LOGIN_CHANNEL_CD=ch, LAST_IDENTITY_VERIFIED_AT=joined, **who)
        rows['MBR_MEMBER_DETAIL'].append(d)
        la = copy.deepcopy(base['MBR_LOGIN_ACCOUNT'][0])
        la.update(LOGIN_ACCOUNT_ID=1000 + mid, MEMBER_ID=mid, EXTERNAL_ACCOUNT_IDENTIFIER_VAL='naver:demo%04d' % mid,
                  PROVIDER_PROFILE_JSON_ENC='ENC({"name":"%s"})' % nm, LAST_LOGIN_AT='2026-12-15 21:00:00', **who)
        rows['MBR_LOGIN_ACCOUNT'].append(la)
        for c0 in base['MBR_CONSENT']:
            c = copy.deepcopy(c0)
            c.update(CONSENT_ID=consent_id, MEMBER_ID=mid, CONSENT_CHANGED_AT=joined, SALES_CHANNEL_CD=ch, **who)
            consent_id += 1
            rows['MBR_CONSENT'].append(c)
        j = copy.deepcopy(base['MBR_JOIN_ATTRIBUTION'][0])
        age = int(joined[:4]) - int(birth[:4])   # 가입 당시 연령대
        j.update(MEMBER_ID=mid, JOIN_CHANNEL_CD=ch, JOIN_AGE_GROUP_CD='AGE_%d_%d' % (age // 5 * 5, age // 5 * 5 + 4) if age >= 20 else j['JOIN_AGE_GROUP_CD'],
                 JOIN_OS_CD={'PC': 'WINDOWS', 'MOBILE_WEB': 'IOS', 'APP': 'ANDROID'}[ch], **who)
        jn, fv, ref = DEMO_ATTRIBUTION.get(mid, (None, None, None))
        for pre, v in (('JOIN_UTM_', jn), ('FIRST_VISIT_UTM_', fv)):
            for k, x in zip(('SOURCE_VAL', 'MEDIUM_VAL', 'CAMPAIGN_VAL'), v or (None, None, None)):
                j[pre + k] = x
        j['REFERRER_DOMAIN_VAL'] = ref
        rows['MBR_JOIN_ATTRIBUTION'].append(j)
        # 등급 변경 이력: 가입 1행과 (등급이 웰컴이 아니면) 월 배치 1행 (구현 IM-671 A)
        rows['MBR_MEMBER_GRADE_CHANGE_HIST'].append(dict(MEMBER_GRADE_CHANGE_HIST_ID=1000 + mid * 2, MEMBER_ID=mid, AFTER_GRADE_ID=1, CHANGE_REASON_CD='JOIN', CHANGED_AT=joined, **who))
        if grade != 1:
            rows['MBR_MEMBER_GRADE_CHANGE_HIST'].append(dict(MEMBER_GRADE_CHANGE_HIST_ID=1001 + mid * 2, MEMBER_ID=mid, EVALUATION_YM='202610', BEFORE_GRADE_ID=1, AFTER_GRADE_ID=grade,
                CHANGE_REASON_CD='BATCH', CHANGED_AT='2026-11-01 03:00:00', CREATED_BY_TYPE_CD='BATCH', CREATED_BY='MBR_GRADE_BATCH', CREATED_AT='2026-11-01 03:00:00'))


def split_color(c):
    """시안 컬러 이름 'BlackLeather' → ('Black', 'Leather'), 'EcruAndNavy' → ('EcruAndNavy', None)"""
    for m in MATERIAL:
        if c.endswith(m) and c != m:
            return c[:-len(m)].replace('InWaxed', ''), m
    return c, None


def words(c):
    return re.sub(r'(?<!^)(?=[A-Z])', ' ', c).replace(' And ', ' and ')


def image_index(src):
    files = {}
    for f in os.listdir(src):
        m = re.match(r'^(mens|womens|bags|acc)(.+?)In([A-Z][A-Za-z0-9]+?)_([ac])(\d+)\.webp$', f)
        if m: files.setdefault((m.group(1), m.group(2), m.group(3)), []).append((m.group(4), int(m.group(5)), f))
    return {k: sorted(v) for k, v in files.items()}


def launch_times():
    """스타일마다 출시(공개) 시각 (메인 New In, 구현 IM-359 A). 가장 최근부터 여성·남성·공용을 번갈아 6시간 간격으로 놓아
    신상품순이 성별마다 다르게 보이게 한다. 가장 이른 출시가 11-01 10:00, 늦어도 11-13 (12-01 마크다운 전)"""
    from datetime import datetime, timedelta
    by = {g: [i for i, st in enumerate(STYLES) if st[4] == g] for g in ('FEMALE', 'MALE', 'UNISEX')}
    order = []  # 가장 최근 → 오래된 순
    while any(by.values()):
        for g in ('FEMALE', 'MALE', 'FEMALE', 'MALE', 'UNISEX'):
            if by[g]: order.append(by[g].pop())
    base = datetime(2026, 11, 1, 10, 0)
    n = len(order)
    step = timedelta(minutes=min(360, 12 * 24 * 60 // n))  # 49개일 때 6시간, 상품이 늘면 11-01~11-13 안에 들게 줄임
    return {i: (base + step * (n - 1 - rank)).strftime('%Y-%m-%d %H:%M:%S') for rank, i in enumerate(order)}


# ---------------------------------------------------------------- 상세 문구 (구현 IM-417 A)
# 시안 상세 쪽(시안 폴더의 {접두어}{스타일}In{컬러}.html)에서 DESCRIPTION, Composition, Made in, Model [Wears], Dimensions를 읽는다.
# 세탁 기호·실측은 시안에 없어 대분류별 예시 값을 만든다 (코드는 공통코드 CARE_SYMBOL·MEASUREMENT_PART).
COUNTRY = {'Italy': 'IT', 'Portugal': 'PT', 'United Kingdom': 'GB', 'Japan': 'JP', 'Spain': 'ES', 'Romania': 'RO', 'China': 'CN',
           'Turkey': 'TR', 'France': 'FR', 'Bulgaria': 'BG', 'Morocco': 'MA', 'India': 'IN', 'Scotland': 'GB', 'Korea': 'KR'}
CARE = {'OUTER': ['DRY_CLEAN', 'DO_NOT_WASH', 'DO_NOT_BLEACH', 'DO_NOT_TUMBLE_DRY', 'IRON_LOW'],
        'TOP': ['WASH_30', 'DO_NOT_BLEACH', 'DO_NOT_TUMBLE_DRY', 'FLAT_DRY', 'IRON_LOW'],
        'BOTTOM': ['WASH_30', 'DO_NOT_BLEACH', 'DO_NOT_TUMBLE_DRY', 'LINE_DRY', 'IRON_MEDIUM'],
        'DRESS': ['HAND_WASH', 'DO_NOT_BLEACH', 'DO_NOT_TUMBLE_DRY', 'LINE_DRY', 'IRON_LOW'],
        'SHOES': ['DO_NOT_WASH', 'DO_NOT_BLEACH', 'DO_NOT_TUMBLE_DRY', 'DO_NOT_IRON', 'DO_NOT_DRY_CLEAN'],
        'BAG': ['DO_NOT_WASH', 'DO_NOT_BLEACH', 'DO_NOT_TUMBLE_DRY', 'DO_NOT_IRON', 'DO_NOT_DRY_CLEAN'],
        'ACC': ['HAND_WASH', 'DO_NOT_BLEACH', 'DO_NOT_TUMBLE_DRY', 'FLAT_DRY', 'DO_NOT_IRON']}
# 실측 예시: 대분류 → 부위 → (가운데 사이즈 값 cm, 한 사이즈마다 더하는 값)
MEASURE = {'OUTER': {'TOTAL_LENGTH': (80, 2), 'SHOULDER_WIDTH': (47, 2), 'CHEST_WIDTH': (58, 3), 'SLEEVE_LENGTH': (63, 1.5)},
           'TOP': {'TOTAL_LENGTH': (70, 2), 'SHOULDER_WIDTH': (45, 2), 'CHEST_WIDTH': (54, 3), 'SLEEVE_LENGTH': (61, 1.5)},
           'DRESS': {'TOTAL_LENGTH': (112, 1), 'SHOULDER_WIDTH': (38, 1.5), 'CHEST_WIDTH': (46, 3), 'SLEEVE_LENGTH': (58, 1)},
           'BOTTOM': {'TOTAL_LENGTH': (102, 1), 'WAIST_WIDTH': (39, 2.5), 'HIP_WIDTH': (51, 2.5), 'THIGH_WIDTH': (31, 1.5), 'RISE': (29, 0.5),
                      'HEM_WIDTH': (21, 0.5)},
           'SHOES': {'HEEL_HEIGHT': (3, 0)}}


def _list(v):
    return json.loads(v) if isinstance(v, str) else (v or [])


DEMO_ATTR = {'NECKLINE': 'CREW', 'BUTTON_TYPE': 'HORN', 'CLOSURE_TYPE': 'BUTTON', 'BELT_YN': 'Y', 'EPAULET_YN': 'Y'}


def _text(s):
    t = re.sub(r'\s+', ' ', html.unescape(re.sub(r'<[^>]+>', '', s))).strip()
    # 시안 브랜드 이름은 쓰지 않는다 (IM-337 A): JW Anderson·JWA → MONOWAVE·MW
    t = re.sub(r'\b(MONCLER|PRINGLE( OF SCOTLAND)?)\b', 'MONOWAVE', t, flags=re.I)  # 협업 브랜드 이름도 쓰지 않음
    t = re.sub(r'\bFAGGOTS?\b', '', t, flags=re.I)
    return re.sub(r'\bJWA\b', 'MW', re.sub(r'\bJW ANDERSON\b', 'MONOWAVE', t, flags=re.I))


def mockup_detail(src, dept, key, cname):
    """시안 상세 쪽 한 개 → 설명, 상세 항목(이름 → 값 목록), 없으면 None"""
    f = os.path.join(os.path.dirname(src), f'{dept}{key}In{cname}.html')
    if not os.path.exists(f): return None
    s = open(f, encoding='utf-8').read()
    s = s[s.index('<main'):s.index('</main>')]
    d = re.search(r'<span>DESCRIPTION</span>.*?<p>(.*?)</p>', s, re.S)
    det = s[s.index('<span>DETAILS</span>'):]
    det = det[:det.index('SHIPPING')]
    items = {}
    for b, m in re.findall(r'<b>([^<]*)</b>\s*<mark>([^<]*)</mark>', det):
        items[_text(b)] = _text(m)
    return {'desc': _text(d.group(1)) if d else None, 'items': items}


def split_desc(text, limit=334):
    """요약 칸(334자)에 들어가는 문장까지 요약, 나머지는 디자이너 노트"""
    if not text or len(text) <= limit: return text, None
    sents = re.split(r'(?<=\.) ', text)
    head = ''
    for i, t in enumerate(sents):
        if len(head) + len(t) + 1 > limit: return head.strip(), ' '.join(sents[i:])
        head += t + ' '
    return head.strip(), None


def composition(items):
    parts = [(k[len('Composition ['):-1], v) for k, v in items.items() if k.startswith('Composition [')]
    if not parts: return None
    if len(parts) == 1: return parts[0][1]
    return '; '.join(f'{p}: {v}' for p, v in parts)


def measurements(large, parts, sizes):
    base = MEASURE.get(large)
    if not base or not parts or sizes == ['FREE']: return None
    mid = (len(sizes) - 1) / 2
    out = {}
    for i, sz in enumerate(sizes):
        row = {}
        for p in parts:
            if p == 'FOOT_LENGTH' and sz.startswith('S'):
                row[p] = round(int(sz[1:]) / 10 + 1, 1)
            elif p in base:
                v, step = base[p]
                row[p] = round(v + (i - mid) * step, 1)
        out[sz] = {k: (int(v) if float(v).is_integer() else v) for k, v in row.items()}
    return out


def model_wears(text, sizes):
    """'Size M | 189cm Tall' → (키, 우리 사이즈 중 같은 값 또는 가운데 사이즈)"""
    m = re.search(r'(\d{3})\s*cm', text or '')
    s = re.search(r'Size\s+(\S+)', text or '')
    if not m: return None, None
    size = s.group(1) if s and s.group(1) in sizes else sizes[len(sizes) // 2]
    return int(m.group(1)), size



def build(src):
    os.makedirs(THUMB_DIR, exist_ok=True)
    launch = launch_times()
    data, warn = SEED.TD.build()
    if warn: sys.exit('테스트 데이터 경고: ' + '; '.join(warn[:5]))
    T = {t['t']: t for _, t, _ in data}
    D = {t['t']: [r for r, _ in d] for _, t, d in data}
    seed_keys = SEED.seed_rows(data)[1]
    rows = {}  # 테이블 → 행 목록 (넣는 순서는 KEEP 다음 상품)
    for tn in KEEP:
        rows[tn] = [copy.deepcopy(r) for i, (r, _) in enumerate(next(d for _, t, d in data if t['t'] == tn)) if (tn, i) not in seed_keys]
    # 데모 결제 창이 보여 주는 간편결제사마다 라우팅 (구현 IM-878 A): 테스트 데이터의 카카오페이 행을 본뜬다
    kakao = next(r for r in rows['PAY_PG_SETTING'] if r.get('EASY_PAY_PROVIDER_CD') == 'KAKAO_PAY')
    for n, c in enumerate(['NAVER_PAY', 'TOSS_PAY', 'PAYCO', 'SAMSUNG_PAY', 'APPLE_PAY']):
        rows['PAY_PG_SETTING'].append(dict(copy.deepcopy(kakao), PG_SETTING_ID=101 + n, EASY_PAY_PROVIDER_CD=c))
    for b in rows['PRD_BRAND']:
        b['BRAND_NM'] = BRAND_EN.get(b['BRAND_CD'], b['BRAND_NM'])
    extra_members(rows)
    second_admin(rows)
    cat = {r['CATEGORY_PATH_KEY_VAL']: r for r in D['PRD_CATEGORY']}
    mid = {r['CATEGORY_PATH_KEY_VAL']: r for r in D['PRD_CATEGORY'] if r['CATEGORY_LEVEL_VAL'] == 2}
    imgs = image_index(src)

    # ---- 컬러 마스터: 이미 있는 영문 이름은 그대로, 없으면 새 행 (코드 2~4자 대문자, 표준 이름 = 영문 표시 이름)
    color_by_name = {r['COLOR_ENGLISH_NM'].replace(' ', ''): r for r in rows['PRD_COLOR'] if r['USE_YN'] == 'Y'}
    used_cd = {r['COLOR_CD'] for r in rows['PRD_COLOR']}
    tmpl_c = next(r for r in D['PRD_COLOR'] if r['COLOR_CD'] == 'BK')
    nid = [ID0['COLOR']]

    def color(name):
        if name in color_by_name: return color_by_name[name]
        parts = name.split('And')
        multi = len(parts) > 1 or name in MULTI_COLORS
        # 모르는 이름을 여러 색으로 넣지 않는다: 한 가지 색이 색 찾기에서 빠졌던 원인 (AI-109 A). 사진을 보고 COLOR_WORDS나 MULTI_COLORS에 더한다
        if not multi and name not in _CW: sys.exit(f'컬러 계열을 모르는 이름: {name}')
        fam, hexv = ('MULTI', None) if multi else _CW[name]
        cap = re.findall(r'[A-Z]', name)
        for cand in [''.join(cap)[:4] if len(cap) > 1 else name[:2].upper(), name[:3].upper(), name[:4].upper()] + [f'{name[:2].upper()}{i}' for i in range(10)]:
            if len(cand) >= 2 and cand not in used_cd and re.fullmatch(r'[A-Z0-9]{2,4}', cand): break
        used_cd.add(cand)
        r = copy.deepcopy(tmpl_c)
        r.update(COLOR_ID=nid[0], COLOR_CD=cand, COLOR_NM=words(name), COLOR_ENGLISH_NM=words(name), COLOR_FAMILY_CD=fam, COLOR_HEX_VAL=hexv,
                 COLOR_PALETTE_TYPE_CD='SEASONAL', COLOR_LIGHTNESS_BAND_CD=None, COLOR_SATURATION_BAND_CD=None, COLOR_UNDERTONE_CD=None,
                 EXTERNAL_COLOR_STANDARD_CD=None, EXTERNAL_COLOR_REFERENCE_NO=None, SORT_SN=nid[0], FIRST_USED_AT='2026-10-20 11:00:00',
                 DYE_TRANSFER_CAUTION_YN='N', METAMERISM_CHECK_YN='N')
        nid[0] += 1
        rows['PRD_COLOR'].append(r); color_by_name[name] = r
        return r

    tmpl = {t: next(r for r in D[t] if r.get('STYLE_ID') == 4) for t in ('PRD_STYLE', 'PRD_STYLE_CONTENT', 'PRD_STYLE_SALE_DETAIL')}
    tmpl['PRD_STYLE_COLOR'] = next(r for r in D['PRD_STYLE_COLOR'] if r['STYLE_COLOR_ID'] == 5)
    tmpl['PRD_SKU'] = next(r for r in D['PRD_SKU'] if r['SKU_ID'] == 7)
    tmpl['LIST'] = next(r for r in D['PRD_PRICE_HIST'] if r['PRICE_HIST_ID'] == 15)
    tmpl['SALE'] = next(r for r in D['PRD_PRICE_HIST'] if r['PRICE_HIST_ID'] == 16)
    tmpl['NOTICE'] = next(r for r in D['PRD_STYLE_DISPLAY_CONTENT_HIST'] if r['STYLE_DISPLAY_CONTENT_HIST_ID'] == 18)
    tmpl['MEDIA'] = next(r for r in D['PRD_STYLE_MEDIA'] if r['STYLE_MEDIA_ID'] == 1)
    tmpl['STOCK'] = next(r for r in D['INV_STOCK'] if r['STOCK_ID'] == 1)
    tmpl['OPENING'] = next(r for r in D['INV_STOCK_LEDGER'] if r['STOCK_LEDGER_REASON_CD'] == 'OPENING_STOCK')
    tmpl['REQUEST'] = next(r for r in D['PRD_PRICE_CHANGE_REQUEST'] if r['PRICE_CHANGE_REQUEST_ID'] == 9)
    loc = next(r for r in rows['SCM_WAREHOUSE_LOCATION'] if r['WAREHOUSE_ID'] == 1)
    req_init, req_md = 801, 802  # 가격 변경 요청 2건: 최초 가격 등록(전 스타일), 12월 마크다운(할인 스타일)
    basis_init, basis_md = [], []
    for t in ('PRD_PRICE_CHANGE_REQUEST', 'PRD_STYLE', 'PRD_STYLE_CONTENT', 'PRD_STYLE_SALE_DETAIL', 'PRD_STYLE_COLOR', 'PRD_SKU', 'PRD_PRICE_HIST', 'PRD_STYLE_MEDIA',
              'PRD_STYLE_DISPLAY_CONTENT_HIST', 'INV_STOCK'):
        rows[t] = []
    ids = dict(ID0)
    seq_by_item = {}
    image_list = []

    def nxt(k):
        ids[k] += 1
        return ids[k] - 1

    stories = []  # (스타일 ID, 품번, 성별, 대분류, 콘텐츠 행, 이야기) — 코디 품번은 모든 스타일을 만든 뒤 채운다 (IM-441 A)
    for n, (dept, key, name, path, gender, price, max_colors) in enumerate(STYLES):
        if n == ORIG_STYLES:  # 세트 품번(MW26FWTS107)을 새 상품보다 먼저 잡아 둔다 (2026-12-20 상품 추가)
            top_item = next(r['STYLE_NO'] for r in rows['PRD_STYLE'] if r['STYLE_NM'] == SET_STYLE[1])[6:8]
            seq_by_item[top_item] += 1; SET_NO.append(f"MW26FW{top_item}{seq_by_item[top_item] + 100:03d}")
        avail = sorted(c for (d, s, c) in imgs if d == dept and s == key)
        if not avail: sys.exit(f'이미지 없음: {dept}{key}')
        small = cat[path]; md = mid[path.rsplit('/', 1)[0]]
        item = md['STYLE_NO_ITEM_CD']
        seq_by_item[item] = seq_by_item.get(item, 0) + 1
        style_no = f"MW26FW{item}{seq_by_item[item] + 100:03d}"
        sid = nxt('STYLE')
        md_pct = MARKDOWN.get(key)
        sale = price if not md_pct else int(price * (100 - md_pct) / 100) // 1000 * 1000
        list_id, sale_id = nxt('PRICE'), nxt('PRICE')
        cur_sale_id = sale_id
        st = copy.deepcopy(tmpl['PRD_STYLE'])
        st.update(STYLE_ID=sid, STYLE_NO=style_no, STYLE_NM=name, CATEGORY_ID=small['CATEGORY_ID'], TARGET_GENDER_CD=gender,
                  LIST_PRICE_AMT=price, CURRENT_SALE_PRICE_AMT=sale, CURRENT_DISCOUNT_RT=md_pct or 0, LOWEST_SALE_PRICE_AMT=sale,
                  MAX_DISPLAY_DISCOUNT_RT=md_pct or 0, DISCOUNT_LIMIT_RT=50, **CREATED)
        at = launch[n]
        st.update(SALE_START_AT=at, DISPLAY_START_AT=at, FIRST_SALE_STARTED_AT=at, FIRST_DISPLAYED_AT=at)
        if name in HIDDEN_STYLES: st['SALE_STATUS_CD'] = 'SUSPENDED'
        rows['PRD_STYLE'].append(st)
        sizes = SIZES[small['SIZE_SYSTEM_CD']]
        chosen = avail[:max_colors]
        large = path.split('/')[0]
        details = {c: mockup_detail(src, dept, key, c) for c in chosen}
        first = next((v for v in details.values() if v), {'desc': None, 'items': {}})
        summary, note = split_desc(first['desc'])
        made = first['items'].get('Made in')
        comp = composition(first['items'])
        parts = json.loads(small['SIZE_MEASUREMENT_PART_JSON']) if small.get('SIZE_MEASUREMENT_PART_JSON') else []
        meas = measurements(large, parts, sizes)
        ct = copy.deepcopy(tmpl['PRD_STYLE_CONTENT'])
        ct.update(STYLE_ID=sid, MANUFACTURER_NM='MONOWAVE Co., Ltd.', SUMMARY_DESC=summary, DESIGNER_NOTE_CN=note,
                  MANUFACTURING_COUNTRY_JSON=json.dumps([COUNTRY.get(made, 'KR')]),
                  # 국외 제조면 수입자 필수 (상품 L14 B, 검수·수정 검수 필수 조건): 데모는 브랜드가 직접 수입 (관리자 08)
                  IMPORTER_NM=None if COUNTRY.get(made, 'KR') == 'KR' else 'MONOWAVE Co., Ltd.',
                  ITEM_NOTICE_JSON=json.dumps({k: v for k, v in [('소재', comp), ('크기', first['items'].get('Dimensions'))] if v}, ensure_ascii=False) if comp else None,
                  CARE_SYMBOL_JSON=json.dumps(CARE[large]), SIZE_MEASUREMENT_JSON=json.dumps(meas) if meas else None,
                  # 소분류 필수 상세 속성 (PC-219 A, 검수·수정 검수 필수 조건): 데모 값 (관리자 08)
                  DETAIL_ATTRIBUTE_JSON=json.dumps({k: DEMO_ATTR[k] for k in _list(small.get('REQUIRED_DETAIL_ATTRIBUTE_JSON'))}) or None
                  if small.get('REQUIRED_DETAIL_ATTRIBUTE_JSON') else None)
        rows['PRD_STYLE_CONTENT'].append(ct)
        sd = copy.deepcopy(tmpl['PRD_STYLE_SALE_DETAIL']); sd.update(STYLE_ID=sid, BOX_SIZE_CD=small.get('DEFAULT_BOX_SIZE_CD') or 'SMALL')
        rows['PRD_STYLE_SALE_DETAIL'].append(sd)
        lr = copy.deepcopy(tmpl['LIST']); lr.update(PRICE_HIST_ID=list_id, STYLE_ID=sid, LIST_PRICE_AMT=price, PRICE_CHANGE_REQUEST_ID=req_init)
        sr = copy.deepcopy(tmpl['SALE']); sr.update(PRICE_HIST_ID=sale_id, STYLE_ID=sid, SALE_PRICE_AMT=price, PRICE_CHANGE_REQUEST_ID=req_init)
        rows['PRD_PRICE_HIST'] += [lr, sr]
        if md_pct:  # 11-01 정가 판매가 행을 12-01에 끝내고, 할인 판매가 행을 12-01부터
            sr.update(APPLY_END_AT='2026-12-01 00:00:00', ENDED_AT='2026-12-01 00:00:00')
            cur_sale_id = nxt('PRICE')
            mr = copy.deepcopy(tmpl['SALE'])
            mr.update(PRICE_HIST_ID=cur_sale_id, STYLE_ID=sid, SALE_PRICE_AMT=sale, APPLY_START_AT='2026-12-01 00:00:00', APPLIED_AT='2026-12-01 00:00:00',
                      PRICE_CHANGE_REASON_CD='MARKDOWN', MARKDOWN_ROUND_SN=1, PRICE_CHANGE_REQUEST_ID=req_md, CREATED_AT='2026-11-25 10:00:00')
            rows['PRD_PRICE_HIST'].append(mr)
            basis_md.append({'스타일 ID': sid, '최대 할인율': float(round((price - sale) * 100 / price, 1)), '판매가 행 ID': cur_sale_id,
                             '근거 정가 행 ID': list_id, '적용 한도': 50, '한도 출처': 'STYLE_OVERRIDE', '한도 초과': 'N'})
        basis_init.append({'스타일 ID': sid, '최대 할인율': 0.0, '판매가 행 ID': sale_id, '근거 정가 행 ID': list_id, '적용 한도': 50,
                           '한도 출처': 'STYLE_OVERRIDE', '한도 초과': 'N'})
        st.update(CURRENT_PRICE_HIST_ID=cur_sale_id, PRICE_CACHE_UPDATED_AT='2026-12-01 00:00:00' if md_pct else '2026-10-20 11:00:00')
        notice_colors = []
        seen_base = set()
        for ci, cname in enumerate(chosen):
            base, material = split_color(cname)
            # 같은 상품에 같은 바탕 색이 소재만 다르게 또 있으면(예: Mid Blue Suede·Mid Blue Denim) 소재까지 붙인 컬러로 (2026-12-20 상품 추가)
            cm = color(base + material if base in seen_base and material else base)
            seen_base.add(base)
            disp = words(base) + (f' {material}' if material else '')
            notice_colors.append(disp)
            scid = nxt('STYLE_COLOR')
            sc = copy.deepcopy(tmpl['PRD_STYLE_COLOR'])
            sc.update(STYLE_COLOR_ID=scid, STYLE_ID=sid, COLOR_ID=cm['COLOR_ID'], COLOR_DISPLAY_NM=disp, SORT_SN=ci + 1,
                      CURRENT_SALE_PRICE_AMT=sale, CURRENT_PRICE_HIST_ID=cur_sale_id, PRICE_CACHE_UPDATED_AT=st['PRICE_CACHE_UPDATED_AT'],
                      COLOR_HEX_VAL=None, SALE_STATUS_CHANGED_AT=at, FIRST_SALE_STARTED_AT=at, FIRST_DISPLAYED_AT=at)
            if md_pct: sc.update(COMPARISON_BASE_PRICE_AMT=price, COMPARISON_PERIOD_START_AT='2026-12-01 00:00:00')
            # 착용 모델 (시안 Model [Wears], IM-417 A): 키와 착용 사이즈만 (상품 결정 26 B)
            h_cm, fit = model_wears((details.get(cname) or {}).get('items', {}).get('Model [Wears]'), sizes)
            sc.update(FITTING_MODEL_HEIGHT_CM_VAL=h_cm, FITTING_MODEL_WEIGHT_KG_VAL=None, FITTING_SIZE_CD=fit)
            rows['PRD_STYLE_COLOR'].append(sc)
            files = imgs[(dept, key, cname)]
            all_a = [f for k, i, f in files if k == 'a']
            swatch = [f for k, i, f in files if k == 'c'][:1]
            # 카드 썸네일 (IM-364 A): 컬러마다 첫 사진을 상품 부분으로 자른 정사각형 파일 (THUMB_DIR, 저장소 밖)
            # 제품 컷 (IM-365 A): 컬러마다 MAIN, 카드에 마우스를 올리면 보임. 나머지 사진은 착용·상세 3장까지
            plan = []
            cut = os.path.basename(DC.product_cut([os.path.join(src, f) for f in all_a], path.split('/')[0])) if all_a else None
            # 디테일 포인트 확대 3장 (IM-441 A): 첫 컬러의 제품 컷(없으면 첫 사진)을 위·가운데·아래로 잘라 상세 사진 행으로. 갤러리에는 보이지 않음(화면이 story 미디어를 뺌)
            if ci == 0 and all_a:
                point_files = DS.detail_crops(os.path.join(src, cut or all_a[0]), THUMB_DIR, style_no, large)
            if all_a:  # 컬러마다 (카드에서 컬러를 고르면 사진도 바뀜, IM-364 A·IM-365 A [보완])
                tf = f'{style_no}_{cm["COLOR_CD"]}_thumb.webp'
                DC.make_thumb(os.path.join(src, all_a[0]), os.path.join(THUMB_DIR, tf), path.split('/')[0])
                plan.append(('thumbs/' + tf, 'THUMBNAIL'))
            if cut: plan.append((cut, 'MAIN'))
            rest = [f for f in all_a if f != cut][:3]
            plan += [(f, 'WEARING' if j == 0 else 'DETAIL') for j, f in enumerate(rest)] + [(f, 'SWATCH') for f in swatch]
            if ci == 0 and all_a:
                plan += [('thumbs/' + f, 'DETAIL') for f in point_files]
                fam0 = DS.family(comp, name, path)
                if DS.fabric_image(fam0): plan.append((DS.fabric_image(fam0), 'FABRIC_CLOSEUP'))
            story_media = {}
            for j, (f, typ) in enumerate(plan):
                mid_ = nxt('MEDIA')
                rel = f'demo/{style_no}/{file_nm(f)}'
                image_list.append((f, rel))
                m = copy.deepcopy(tmpl['MEDIA'])
                m.update(STYLE_MEDIA_ID=mid_, STYLE_ID=sid, STYLE_COLOR_ID=scid, MEDIA_TYPE_CD=typ, MEDIA_TITLE_NM=f'{name} {disp} {j + 1}',
                         ALTERNATIVE_TEXT_CN=f'{name} in {disp}', SORT_SN=j + 1, MEDIA_URL=rel, ORIGINAL_FILE_NM=file_nm(f), MIME_TYPE_VAL='image/webp',
                         FILE_SIZE_BYTE_VAL=os.path.getsize(os.path.join(THUMB_DIR, f[7:]) if f.startswith('thumbs/') else (os.path.join(DS.GEN_DIR, f[10:]) if f.startswith('generated/') else os.path.join(src, f))), FILE_SHA256_HASH=f'SHA256({file_nm(f)})', WIDTH_PIXEL_VAL=None, HEIGHT_PIXEL_VAL=None,
                         FILE_RETAIN_UNTIL_AT=None, DELETED_BY_TYPE_CD=None, DELETED_BY=None, DELETED_AT=None, CAPTURED_AT=None,
                         FOCAL_X_RATIO_VAL=None, FOCAL_Y_RATIO_VAL=None, CREATED_AT='2026-10-20 11:00:00', FILE_REVIEWED_AT='2026-10-20 11:00:00')
                rows['PRD_STYLE_MEDIA'].append(m)
                if ci == 0 and f.startswith('thumbs/') and '_point' in f: story_media.setdefault('points', []).append(mid_)
                if ci == 0 and typ == 'FABRIC_CLOSEUP': story_media['production'] = mid_
            if ci == 0: first_story_media = story_media
            for si, size in enumerate(sizes):
                skid = nxt('SKU')
                sk = copy.deepcopy(tmpl['PRD_SKU'])
                sk.update(SKU_ID=skid, STYLE_COLOR_ID=scid, SIZE_CD=size, SKU_NO=f'{style_no}-{cm["COLOR_CD"]}-{size}', SORT_SN=si + 1,
                          SALE_STATUS_CHANGED_AT=at, FIRST_SALE_STARTED_AT=at, CREATED_AT=at)
                rows['PRD_SKU'].append(sk)
                # 재고: 대부분 넉넉히, 일부는 품절·남은 수량 표시가 보이게 (상품 API 남은 수량 표시 기준 5개)
                h = (sid * 31 + scid * 7 + si * 13) % 17
                normal = 0 if h == 0 else (5 if h in (1, 2) else 8 + h * 2)
                sk_st = copy.deepcopy(tmpl['STOCK'])
                orderable = max(normal - 2, 0)
                sk_st.update(STOCK_ID=nxt('STOCK'), WAREHOUSE_ID=1, WAREHOUSE_LOCATION_ID=loc['WAREHOUSE_LOCATION_ID'], SKU_ID=skid, NORMAL_QTY=normal, DEFECTIVE_QTY=0,
                             INSPECTION_PENDING_QTY=0, HOLD_QTY=0, RESERVED_QTY=0, ALLOCATED_QTY=0, SAFETY_STOCK_QTY=DEMO_SAFETY, SAFETY_STOCK_MANUAL_YN='N',
                             SAFETY_STOCK_MANUAL_END_DT=None, REORDER_POINT_QTY=DEMO_REORDER, FIRST_GENERAL_ORDERABLE_AT='2026-11-01 00:00:00',
                             SOLD_OUT_AT='2026-11-01 00:00:00' if orderable == 0 else None, STOCK_GRADE_CANDIDATE_CD=None,
                             STOCK_GRADE_CANDIDATE_MONTH_CNT=None, STOCK_QUANTITY_CHANGED_AT='2026-11-01 00:00:00', LAST_PRODUCTION_INBOUND_AT='2026-10-30 15:00:00',
                             LAST_OUTBOUND_AT=None, CREATED_AT='2026-10-30 15:00:00')
                rows['INV_STOCK'].append(sk_st)
        # 상세 이야기 콘텐츠 (상품 PC-357 A, 구현 IM-438 A·IM-439 B·IM-441 A)
        sm = locals().get('first_story_media') or {}
        sto, fam, fit_key = DS.story(large, name, path, comp, summary, gender, sm.get('points', []), sm.get('production'))
        ct['FIT_CD'] = DS.fit_cd(large, fit_key)
        stories.append((sid, style_no, gender, large, ct, sto))
        first_story_media = None
        nt = copy.deepcopy(tmpl['NOTICE'])
        group = small['ITEM_NOTICE_GROUP_CD']
        nt.update(DISPLAY_START_AT=at, CREATED_AT=at)
        nt.update(STYLE_DISPLAY_CONTENT_HIST_ID=nxt('DISPLAY'), STYLE_ID=sid, ITEM_NOTICE_GROUP_CD=group, CONTENT_HASH=f'SHA256(demo_{style_no}_notice_v1)',
                  CONTENT_JSON=json.dumps(dict(
                      [('품목군', group)] + ([('소재', comp)] if comp else []) + [('색상', ', '.join(notice_colors))]
                      + ([('치수', ', '.join(sizes))] if sizes != ['FREE'] else ([('크기', first['items']['Dimensions'])] if first['items'].get('Dimensions') else []))
                      + [('제조자', 'MONOWAVE Co., Ltd.'), ('제조국', made or 'Korea'), ('제조연월', '2026-09'),
                         ('세탁방법 및 취급 시 주의사항', 'See care symbols' if large not in ('SHOES', 'BAG') else 'Keep away from water and direct sunlight'),
                         ('품질보증기준', '1 year from purchase'), ('A/S 책임자와 전화번호', 'Customer Service 1588-0000')]), ensure_ascii=False))
        rows['PRD_STYLE_DISPLAY_CONTENT_HIST'].append(nt)
    # 코디 품번 (STYLE INFO, IM-439 B): 자기 자신 + 같은 성별(공용 포함)의 다른 대분류 상품 3개, 대분류 순서 고정, 스타일 번호로 돌려 고름
    order_l = ['OUTER', 'TOP', 'BOTTOM', 'DRESS', 'SHOES', 'BAG', 'ACC']
    for sid_, no_, gd, lg, ct_, sto in stories:
        picks = [no_]
        for lg2 in order_l:
            if lg2 == lg or len(picks) >= 4: continue
            cand = [x for x in stories if x[3] == lg2 and (x[2] == gd or 'UNISEX' in (x[2], gd))]
            if cand: picks.append(cand[sid_ % len(cand)][1])
        sto['styleInfo'] = picks
        ct_['STORY_JSON'] = json.dumps(sto, ensure_ascii=False)
    add_busan_and_set(rows, tmpl, nxt, seq_by_item, req_init, basis_init)
    # 나머지 SKU도 창고마다 수량 0인 현재고 행이 있다 (재고 2-2 A, 구현 IM-620 A)
    have_st = {(x['SKU_ID'], x['WAREHOUSE_ID']): x for x in rows['INV_STOCK']}
    for k in rows['PRD_SKU']:
        for w in (1, 2):
            if (k['SKU_ID'], w) in have_st: continue
            z = copy.deepcopy(have_st[(k['SKU_ID'], 3 - w)])
            z.update(STOCK_ID=nxt('STOCK'), WAREHOUSE_ID=w, WAREHOUSE_LOCATION_ID=None, NORMAL_QTY=0, SAFETY_STOCK_QTY=DEMO_SAFETY, REORDER_POINT_QTY=DEMO_REORDER, FIRST_GENERAL_ORDERABLE_AT=None,
                     SOLD_OUT_AT=None, LAST_PRODUCTION_INBOUND_AT=None, LAST_OUTBOUND_AT=None, STOCK_GRADE_CD=None, STOCK_GRADE_EVALUATION_YM=None)
            rows['INV_STOCK'].append(z)
    # 등급은 2차 월 배치가 매긴다: 1차 데모 현재고는 모두 등급 없음 (재고 IC-317 A, 구현 IM-632 A)
    for x in rows['INV_STOCK']:
        x.update({c: None for c in ('STOCK_GRADE_CD', 'STOCK_GRADE_EVALUATION_YM', 'STOCK_GRADE_CANDIDATE_CD', 'STOCK_GRADE_CANDIDATE_MONTH_CNT')})
        assert (x['SAFETY_STOCK_QTY'], x['REORDER_POINT_QTY']) == (DEMO_SAFETY, DEMO_REORDER), x
    # 수량이 있는 현재고마다 기초 재고 원장 1행 (재고 IC-83 A·IC-547 A): 원장 합계 = 현재고. 원장 번호는 DB가 매긴다
    rows['INV_STOCK_LEDGER'] = []
    for x in rows['INV_STOCK']:
        if not (x['NORMAL_QTY'] or x['DEFECTIVE_QTY']): continue
        g = copy.deepcopy(tmpl['OPENING'])
        g.pop('STOCK_LEDGER_ID', None)
        g.update(STOCK_ID=x['STOCK_ID'], LEDGER_KEY_VAL=f"OPENING:{x['STOCK_ID']}", BUSINESS_DT=x['LAST_PRODUCTION_INBOUND_AT'][:10], NORMAL_DELTA_QTY=x['NORMAL_QTY'],
                 DEFECTIVE_DELTA_QTY=x['DEFECTIVE_QTY'], CREATED_AT=x['LAST_PRODUCTION_INBOUND_AT'])
        assert set(g) <= {c[0] for c in T['INV_STOCK_LEDGER']['cols']}, set(g)   # 없는 컬럼은 INSERT에서 조용히 빠지므로
        rows['INV_STOCK_LEDGER'].append(g)
    r1 = copy.deepcopy(tmpl['REQUEST'])
    r1.update(PRICE_CHANGE_REQUEST_ID=req_init, PRICE_CHANGE_REQUEST_NO='PCR-20261015-801', PRICE_CHANGE_TITLE_NM='26FW demo initial prices',
              TARGET_STYLE_CNT=len(basis_init), TARGET_PRICE_ROW_CNT=2 * len(basis_init), APPROVAL_BASIS_JSON=json.dumps(basis_init, ensure_ascii=False))
    r2 = copy.deepcopy(tmpl['REQUEST'])
    r2.update(PRICE_CHANGE_REQUEST_ID=req_md, PRICE_CHANGE_REQUEST_NO='PCR-20261125-802', PRICE_CHANGE_TITLE_NM='26FW demo December markdown',
              TARGET_STYLE_CNT=len(basis_md), TARGET_PRICE_ROW_CNT=len(basis_md), REQUESTED_AT='2026-11-25 10:00:00', CREATED_AT='2026-11-25 10:00:00',
              MAX_REQUESTED_DISCOUNT_RT=max(b['최대 할인율'] for b in basis_md), APPROVAL_BASIS_JSON=json.dumps(basis_md, ensure_ascii=False))
    rows['PRD_PRICE_CHANGE_REQUEST'] = [r1, r2]
    order = KEEP + ['PRD_PRICE_CHANGE_REQUEST', 'PRD_STYLE', 'PRD_STYLE_CONTENT', 'PRD_STYLE_SALE_DETAIL', 'PRD_PRICE_HIST', 'PRD_STYLE_COLOR', 'PRD_SKU', 'PRD_STYLE_MEDIA',
                    'PRD_STYLE_DISPLAY_CONTENT_HIST', 'PRD_SET_COMPONENT', 'INV_STOCK', 'INV_STOCK_LEDGER']
    image_list += [(f, f'editorial/{f}') for fs in EDITORIAL.values() for f in fs]
    image_list += [(f, f'editorial/{f}') for f in HOME_EDITORIAL]
    # 생성한 핏 가이드 사진 (db/demo/generated/fit, 있을 때만)
    image_list += sorted({(f'generated/{o["imageUrl"][len("editorial/"):]}', o['imageUrl']) for *_, sto in stories for o in sto['fitGuide']['options'] if o['imageUrl']})
    return T, rows, order, image_list


if __name__ == '__main__':
    out_dir = sys.argv[1]
    src = os.environ.get('SHOP_DEMO_IMAGE_SOURCE')
    if not src or not os.path.isdir(src): sys.exit('SHOP_DEMO_IMAGE_SOURCE = 시안 저장소 jw-anderson의 images 폴더 경로가 필요합니다')
    have = TSQL.migration_columns()
    T, rows, order, image_list = build(src)
    out = ['SET NAMES utf8mb4;', 'SET FOREIGN_KEY_CHECKS = 0;']
    n = 0
    for tn in order:
        t = dict(T[tn], cols=[c for c in T[tn]['cols'] if c[0] in have[tn]])
        for r in rows[tn]:
            out.append(SEED.insert(t, r)); n += 1
    # 시드의 "등급 없음" 기준을 데모 현재고와 같은 값으로 (구현 IM-632 A). 이미 같아 적용할 것이 없으므로 적용 완료로 둔다
    out.append(f"UPDATE INV_STOCK_GRADE_STANDARD SET DEFAULT_SAFETY_STOCK_QTY = {DEMO_SAFETY}, DEFAULT_REORDER_POINT_QTY = {DEMO_REORDER}, STORAGE_DEFAULT_SAFETY_STOCK_QTY = {DEMO_SAFETY}, "
               f"STORAGE_DEFAULT_REORDER_POINT_QTY = {DEMO_REORDER}, DEFAULTS_APPLIED_AT = '2026-10-31 00:05:00', DEFAULTS_APPLIED_STOCK_CNT = 0 WHERE STANDARD_GRADE_CD = 'NONE';")
    out.append('SET FOREIGN_KEY_CHECKS = 1;')
    head = ('-- 로컬 화면용 데모 데이터 (구현 결정 IM-337 A, IM-344 A). 생성기 tools/pdfgen/ddl/demo_sql.py 출력이라 직접 고치지 않는다.\n'
            '-- 빈 DB(Flyway 적용 뒤)에 한 번 넣는다. 회원·관리자 비밀번호·암호문은 backend ./gradlew demoSeed가 .env 키로 덮어쓴다.\n')
    os.makedirs(out_dir, exist_ok=True)
    open(os.path.join(out_dir, 'demo.sql'), 'w', encoding='utf-8').write(head + '\n'.join(out) + '\n')
    open(os.path.join(out_dir, 'demo_images.tsv'), 'w', encoding='utf-8').write(''.join(f'{a}\t{b}\n' for a, b in image_list))
    print(f'demo.sql {n}행 (스타일 {len(rows["PRD_STYLE"])}, 컬러 {len(rows["PRD_STYLE_COLOR"])}, SKU {len(rows["PRD_SKU"])}, 미디어 {len(rows["PRD_STYLE_MEDIA"])}), 이미지 {len(image_list)}개')
