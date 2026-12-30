# SPDX-License-Identifier: GPL-3.0-only
"""What has to be told word by word about the five Latin languages of latin_pipeline.py.

EVERYDAY: words that OpenBoard marks as possibly offensive for a second meaning, such as German "kommen" (to come),
Portuguese "crianças" (children) or Italian "cappella" (chapel).

A marked word is never put in place of a typo, so these have to be left out of the marks. The measure is the English
list: swear words, slurs and words that are about sex stay marked; animals, food, colors, peoples, faiths and whom
somebody loves do not. en_vocab.py has the same list for English.

MISSPELLED: misspellings so frequent on the web that the counts take them for words. They are left out.
"""

EVERYDAY = {lang: frozenset(words.split()) for lang, words in {
    'es': """
        perro serie caliente chino tonto huevo idiota polvo polvos amarillo maduro madura estúpido escolar inútil conejo
        gallina flauta lesbiana calvo bruja homosexual mango expuesto trío corrida corridas corrido maldición pasivo
        melón melones rabo bisexual chulo desgraciado lactancia afeitado judas escote despreciable ostras supremacía
        gorila insultado impotente faciales carnal lujuria mástil lamer gemidos clímax apestoso entrepierna semental
        empalme naturista estrangulamiento cuchitril gamberro introducciones bestial fecal
        """,
    'fr': """
        sein bande relation professionnelle black séries fous queue trou tante poitrine amateurs épuisé marteau énervé
        soumise pipe flic poteau exposée jouir coincée lesbienne pédale lèvre obsédé lécher coquine excitée uriner judas
        allaitement borgne tata extase débauche tournante décolleté postérieur déshabillé blaireau pointeur rondelle
        raton pomper obscène piper minou poireau maquereau blasé israélite touffe bisexuel voyeur gousse timbré lolo
        naturiste naturisme trique charnel gémissement étouffement volage frisé liche eunuque lactation mandrin babouin
        malpropre pipé bestial urinant plantureuse polisson minette foutaises hardcore
        """,
    'de': """
        kommen gekommen schritt böse extrem mist schmutzig weißer reif sandwich ausgezogen besoffen rasiert dreckig
        dreier latte blasen geblasen lecken lutschen eindringen jüdisch homosexuelle schwuler bisexuell sinnlich stöhnen
        farbiger proxy entblößt genagelt voyeur
        """,
    'pt': """
        crianças negro peito botão garotas adulto lábios rabo rabos sujo vacas seio seios exposto escrava homossexual
        traseiro nojento lésbica anormal maduras coroas pelada proibidas supremacia faciais lamber sufocar piranha
        espancar amadoras chupeta carnal auréola colegiais lactação apalpar cofrinho malcriado fecal bestial voyeur
        """,
    'it': """
        ragazze cinese schifo partner legato seno seni idiota cappella labbra adulto sedere sporco esposto polacco
        spagnola bambola supremo spugna mutande mutandine terrorista silenzioso ebreo padrona lesbica marocchino montata
        impotente supremazia facciale leccare succhiare amatoriali allattamento allattare eccitato indecente bisessuale
        schizzo osceno bestiale scollatura seriali lussuria finocchio carnale rasata rimpiazzo inguine soffocamento
        effeminato ispanico gemito ingoio naturista sessantanove esibizionista
        """,
}.items()}

MISSPELLED = {lang: frozenset(words.split()) for lang, words in {
    'es': 'porfavor',
    'fr': 'parceque parmis celà',
    'de': 'garnicht garnichts immernoch nichtmal schonmal soviele',
    'pt': '',
    'it': '',
}.items()}
