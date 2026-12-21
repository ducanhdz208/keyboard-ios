# SPDX-License-Identifier: GPL-3.0-only
"""Hand-written lists for the English vocabulary: how some words are written, and what the word lists get wrong."""
# Written this way whatever the texts do.
FIXED = """TV TVs USA UK EU NBA NFL NHL MLB UFC FIFA UEFA NASA NATO FBI CIA DNA RNA CEO CFO CTO GPS PDF PDFs DVD DVDs CD CDs HTML CSS USB URL URLs NYC DC PC PCs
HIV SUV SUVs ATM ATMs GPA IELTS TOEFL GMAT PhD BBC CNN BMW IBM KFC IKEA BTS MIT UCLA NYU VPN VPNs AI API APIs SQL JSON XML GPU GPUs CPU CPUs HDMI RGB FAQ FAQs VIP DJ DJs BBQ
COVID IQ UFO UFOs ADHD GDP UNESCO UNICEF HBO MTV ABC NBC CBS MVP NPC NPCs DNS iOS macOS iPhone iPhones iPad iPads iPod iMac iCloud iTunes iMessage AirPods AirPod AirDrop MacBook
YouTube YouTuber YouTubers TikTok GitHub PowerPoint LinkedIn WhatsApp WordPress PayPal ChatGPT OpenAI PlayStation Xbox eBay JavaScript TypeScript MySQL
SpongeBob Facebook Instagram Google Twitter Amazon Android Adobe Yahoo Titanic Superman Batman Holocaust Netflix Spotify Pinterest Snapchat Discord? Microsoft Samsung Reddit Wikipedia
Walmart Costco Minecraft Roblox Pokemon Photoshop Gmail Bluetooth Bitcoin? Starbucks McDonald Uber Airbnb Tesla Toyota Honda Nike Adidas Gucci Phoenix Jerry Graham Nick Jay Ford Potter Turner Fisher
Dan Ann Stan Cole Gus Rex Kay Ned Meg Mann Lola Kat Lima Ryan Gemini? Claude Taylor Texas Chile Hindi Joe Ben Bob Tim Tom Jim Kim Sam Ted Leo Ken Ian Eva Ana Mia Amy Lee Ali Jon Kai Roy Ron Jane Anne Kate Luke Matt Josh
Los Las Mr Mrs Ms Dr Jr X-ray? Mac iMovie FaceTime MATLAB AutoCAD LaTeX VinFast Vietnam Vietnamese Hanoi Saigon Hogwarts Hermione Xmas English French German Spanish Chinese Japanese Korean""".split()
# Never given a capital: titles, spoken words, abbreviations and names that are mostly something else.
PLAIN = """god lord bible congress senate duke earl gulf commonwealth corp inc ltd blvd hwy drs martian pharaoh shah sheikh messiah bah pos phi tong scram fuhrer swami signora
highlander highlanders cad bing bora berg bello rai rei manu mesa padres wildcats sandman scarface sao banco grange laird sexton lobo cade shang bala babu tata reeves sept oct nov dec jan feb mar apr jun jul aug
gothic butch realtor realtors rollin parmesan mohawk frisbee muppet donner maison velcro antichrist figaro looney porte motorsport deutsch kohler merlot utopian popsicle popsicles
foosball valium zoloft prozac vaseline tupperware styrofoam polaroid polaroids teflon lycra kleenex sudoku trojan trojans aladdin roms internationale segundo sherpa kudo cation
cabernet riesling gouda dijon formica clary allegra meister salle valerian redstone sturm fallopian camino alta casanova medusa como nada merci frau verde como fleur fez realtor
negro negroes yakuza councillor saviour umm hola wah doo boop namaste botox pilates taekwondo katana wat sakura prem alt haram xanax adderall vicodin choco bootcamp homeworld broads crocs
amor amore dykes spectre greyhound sabre auld centro matic petro panchayat jewellers bolognese ayurvedic rasta carpe trad pinot prosecco sriracha shinobi mujahideen fairtrade airforce
rockstar tres terre leith brill gallo homo hadith exchequer merc omni robo paleo pinoy wifey chai choc negro croc tron vive univ encyclopaedia nutter maximus endo semper juris khun
liga verlag hist proc nacional nationale ballon italiano americano italiana romana vida ciudad nueva nuevo nord norte grupo haus kool boyz smokin dawg gon tri vol comm chem councillor
goldberg? mick jock jack? pat? bud? dick? john? guy? hank? iman mani sig nos ok wifi ebook ebooks scifi lmao lol haha moderna? viagra della leroy? una axe eco del dev rev sim sims? sol dom rom mon gal ina""".split()
PLAIN = [w for w in PLAIN if '?' not in w]; FIXED = [w for w in FIXED if '?' not in w]
# Words that are also a name; which one is meant depends on the words before.
BOTH = """Will May March Mark Bill Jack Frank Rose Grace Bell Apple Windows Max Ray Rob Sue Robin Jean Eve Billy Dean Victor Terry Carol Sandy Cliff Chuck Mason Kitty Pearl Teddy Coke Holly
Mickey Amber Delta Ruby Reed Wade Swift Yang Ginger Lance Heather Valentine Daisy Mercury Java Python Violet Archer Gilbert Iris Jade Patty Trinity Raven Genesis Jasmine Poppy Jasper Atlas Aurora
Hazel Felicity Sawyer Apache Oracle Kindle Turkey Polish Jersey Buffalo Queens Cologne Guinea Concord Anchorage Canton Mecca ID US Hunter Walker Chase Angel Hope Bush Brown Green White Baker Cook Jordan
Penny Rocky Butler Porter Pierce Shepherd Woody Dodge Barbie Verge Barb Sherry Gore Stein Chamberlain Garland Buck Chip Drew Pat Bud Dick John Guy Hank Sonny Willow Olive Autumn Summer Spring Crystal Dawn Candy
Cherry Melody Harmony Joy Faith Charity Destiny Art Gene Grant Lane Miles Pierre Sterling Colt Duke Prince Marine Navy Discord Zoom Slack Signal Notion Word Excel Outlook Messenger Threads Visa Target Shell Orange Subway
Galaxy Oscar Chad Nan Christian Sierra Paris Virginia Georgia Florence Victoria Sydney Austin Lincoln Madison Jackson Dallas Hamilton Milan Troy Kent Chester Dale Glen Brad Rick Wright Smith Miller Carter Cooper Parker Mason
Mars Saturn Pluto Titan Congress Western Eastern Northern Southern Pacific Arctic Internet Lent Advent Easter Trump Roman Welsh Dutch Swiss Finn Dane Czech August Lego Gemini Bitcoin""".split()
# New words that are typos, pieces of other words, or another language's little words.
WRONG = """ight gona youve youll itll youd itis weve heres wheres someones somethings everyones wifes dint wook sook shing hing cking mance publ appl causa cour cours buch devel thro cept abit internets
dans mais nicht eine sind comme tous auch hier voor sich dass wenn nach noch hors suis pero esta toda todo esse etat haut gros banc parti parte parties? musica meer resto comms? lettres nationale tere dere
maki pari sama eine dann actin sein auch hain dint anda bada baca kata masa saya mala lain sion hoon comes? comms? oper terr trac tonk cour uses? ofcourse goodluck hongkong ahold? iphones? alot atleast
neuer cation murs yous mise wold gung bleu ourself pers statin? surg crim cation hala coun facie amor chil eval? prot derp? misc? xxx xxxx improv? myung proc prev wala mook looser liga musica elses mang ello helo ents mish bain hehe? thunk? sone nuys appel coms trop rime?""".split()
WRONG = {w for w in WRONG if '?' not in w}
# Left out as misspellings by the lists of misspellings, but in use.
RIGHT = """segway socal useable lsat ambien wth thx doin goin talkin gettin nothin somethin comin tryin thinkin makin lookin takin sayin workin playin livin walkin runnin sittin sleepin bein layin losin smokin
dyin lyin killin fuckin rappin kickin rollin chillin nuthin foto archiv? vermillion? millennium outta gimme kinda sorta gotta gonna wanna tru til cuz coz""".split()
RIGHT = [w for w in RIGHT if '?' not in w]
# Chat words and names newer than the word lists.
CHAT = """lol lmao lmfao rofl omg omfg idk idc idgaf tbh ngl istg fr frfr imo imho iirc afaik fyi btw brb ttyl wyd wya hmu lmk omw tmr tmrw rn gn gm hbu wbu ily ilysm jk nvm ofc obv tho thru tysm ty np plz pls thx
sry bc cuz coz abt ppl msg prob def rly imma finna yk ig tf stfu smh fomo yolo goat sus lowkey highkey rizz skibidi gyatt gyat delulu slay simp simping situationship iykyk cringe based vibe vibes vibing
selfie selfies emoji emojis meme memes gif gifs hashtag hashtags unfollow unfriend retweet podcast podcasts vlog vlogs vlogger vtuber influencer influencers streamer streamers livestream crypto nft nfts blockchain
wifi app apps url sudo repo repos startup startups fintech edtech chatbot chatbots deepfake deepfakes copilot captcha paywall screenshot screenshots smartwatch powerbank earbuds charger chargers livestreams
covid omicron lockdown lockdowns quarantine vax vaxxed antivax wfh hybrid zoom bruh bro bros sis fam bestie besties homie homies wassup sup yo yup yep yeah nah nope aight ayo yikes welp oop oof meh ew eww ugh
haha hahaha hahahaha hehe hihi lolol xd wtf wth ffs af asap tba tbd rsvp diy bff bffs irl dm dms op pov tldr tl dr aka eta fav faves fave kinda sorta gotta gonna wanna gimme lemme dunno outta oughta
banh mi pho bun cha ao dai tet boba bubble kpop anime manga otaku cosplay bubbletea hotpot ramen matcha latte americano espresso frappe tiktoker tiktokers instagrammable genshin valorant fortnite capcut
gonna whatcha gotcha betcha hafta tryna boutta y'all""".split()
