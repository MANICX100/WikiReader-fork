package org.nsh07.wikireader.ui.homeScreen.viewModel

import android.util.Log
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.AnnotatedString
import androidx.core.text.parseAsHtml
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil3.network.HttpException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.nsh07.wikireader.WikiReaderApplication
import org.nsh07.wikireader.data.AppDatabaseRepository
import org.nsh07.wikireader.data.AppPreferencesRepository
import org.nsh07.wikireader.data.AppStatus
import org.nsh07.wikireader.data.SavedArticle
import org.nsh07.wikireader.data.SavedStatus
import org.nsh07.wikireader.data.SearchHistoryItem
import org.nsh07.wikireader.data.UserLanguage
import org.nsh07.wikireader.data.ViewHistoryItem
import org.nsh07.wikireader.data.WRStatus
import org.nsh07.wikireader.data.WikiApiPageData
import org.nsh07.wikireader.data.WikipediaRepository
import org.nsh07.wikireader.data.langCodeToName
import org.nsh07.wikireader.data.parseSections
import org.nsh07.wikireader.network.HostSelectionInterceptor
import org.nsh07.wikireader.network.NetworkException
import org.nsh07.wikireader.parser.ArticleReferences
import org.nsh07.wikireader.parser.buildRefList
import org.nsh07.wikireader.parser.cleanUpWikitext
import org.nsh07.wikireader.parser.parseArticleSection
import org.nsh07.wikireader.parser.toWikitextAnnotatedString
import org.nsh07.wikireader.ui.settingsScreen.viewModel.PreferencesState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
class HomeScreenViewModel(
    private val appStatusFlow: MutableStateFlow<AppStatus>,
    private val preferencesStateMutableFlow: MutableStateFlow<PreferencesState>,
    private val interceptor: HostSelectionInterceptor,
    private val wikipediaRepository: WikipediaRepository,
    private val appPreferencesRepository: AppPreferencesRepository,
    private val appDatabaseRepository: AppDatabaseRepository
) : ViewModel() {
    private val _appSearchBarState = MutableStateFlow(AppSearchBarState())
    val appSearchBarState: StateFlow<AppSearchBarState> = _appSearchBarState.asStateFlow()

    val backStack = mutableStateListOf<HomeSubscreen>(HomeSubscreen.FeedLoader)

    private val _homeScreenState = MutableStateFlow(HomeScreenState())
    val homeScreenState: StateFlow<HomeScreenState> = _homeScreenState.asStateFlow()

    private val preferencesState: StateFlow<PreferencesState> =
        preferencesStateMutableFlow.asStateFlow()

    private val _searchListState = MutableStateFlow(LazyListState(0, 0))

    val searchListState: StateFlow<LazyListState> = _searchListState.asStateFlow()
    private val _languageSearchStr = MutableStateFlow("")

    val languageSearchStr: StateFlow<String> = _languageSearchStr.asStateFlow()

    val textFieldState: TextFieldState = TextFieldState()
    val snackBarHostState: SnackbarHostState = SnackbarHostState()

    val searchHistoryFlow = appDatabaseRepository.getSearchHistory().distinctUntilChanged()
    val recentLangsFlow = appDatabaseRepository.getRecentLanguages().distinctUntilChanged()
    val userLangsFlow = appDatabaseRepository.getUserLanguages().distinctUntilChanged()

    @OptIn(FlowPreview::class)
    val languageSearchQuery = languageSearchStr.debounce(500L)

    var lastQuery: Pair<String, String>? = null
    private var filesDir: String = ""
    private var loaderJob = Job()
        get() {
            if (field.isCancelled) field = Job()
            return field
        }
    private var searchDebounceJob: Job? = null

    val appStatus = appStatusFlow

    private var colorScheme: ColorScheme = lightColorScheme()
    private var typography: Typography = Typography()
    private var fromLink: Boolean = false

    init {
        viewModelScope.launch(Dispatchers.IO) {
            var collectAppStatus = true

            userLangsFlow.first().let {
                if (it.isEmpty()) insertUserLanguage(UserLanguage("en", "English", true))
            }

            appStatus.takeWhile { collectAppStatus }.collect {
                if (it == AppStatus.INITIALIZED) {
                    loadFeed()
                    collectAppStatus = false
                }
            }
        }
    }

    fun setFilesDir(path: String) {
        filesDir = path
    }

    fun setCompositionLocals(cs: ColorScheme, tg: Typography) {
        colorScheme = cs
        typography = tg
    }

    fun onAction(action: HomeAction) {
        when (action) {
            is HomeAction.DeleteUserLanguage -> deleteUserLanguage(action.lang)
            is HomeAction.InsertUserLanguage -> viewModelScope.launch {
                insertUserLanguage(action.userLanguage)
            }

            is HomeAction.LoadFeed -> loadFeed()
            is HomeAction.LoadPage -> loadPage(
                title = action.title,
                lang = action.lang,
                random = action.random
            )

            is HomeAction.LoadSavedArticle -> viewModelScope.launch {
                loadSavedArticle(action.pageId, action.lang)
            }

            is HomeAction.LoadSearch -> loadSearch(action.query)
            is HomeAction.LoadSearchResultsDebounced -> loadSearchResultsDebounced(action.query)
            is HomeAction.MarkUserLanguageSelected -> markUserLanguageSelected(action.lang)
            is HomeAction.ReloadPage -> reloadPage(action.persistLang)
            is HomeAction.SaveArticle -> viewModelScope.launch {
                if (backStack.last() is HomeSubscreen.Article) {
                    val last = backStack.last() as HomeSubscreen.Article
                    if (last.savedStatus == SavedStatus.NOT_SAVED) {
                        val status = saveArticle()
                        if (status != WRStatus.SUCCESS)
                            snackBarHostState.showSnackbar(
                                String.format(action.unableToSaveError, status.name)
                            )
                        delay(150L)
                    } else if (last.savedStatus == SavedStatus.SAVED) {
                        val status = deleteArticle(
                            pageId = last.pageId ?: 0,
                            lang = preferencesState.value.lang
                        )
                        if (status != WRStatus.SUCCESS)
                            snackBarHostState.showSnackbar(
                                String.format(action.unableToDeleteError, status.name)
                            )
                    }
                }
            }

            is HomeAction.SetQuery -> textFieldState.setTextAndPlaceCursorAtEnd(action.text)
            is HomeAction.UpdateLanguageSearchStr -> updateLanguageSearchStr(action.str)
            is HomeAction.UpdateRef -> updateRef(action.ref)
            is HomeAction.FocusSearchBar -> {
                focusSearchBar()
                textFieldState.setTextAndPlaceCursorAtEnd(textFieldState.text.toString())
            }

            is HomeAction.HideRef -> hideRef()
            is HomeAction.LoadRandom -> loadPage(title = null, random = true)
            is HomeAction.ScrollToTop -> viewModelScope.launch {
                if (backStack.last() is HomeSubscreen.Article)
                    (backStack[backStack.lastIndex] as HomeSubscreen.Article).listState.scrollToItem(
                        0
                    )
                else if (backStack.last() is HomeSubscreen.Feed)
                    (backStack[backStack.lastIndex] as HomeSubscreen.Feed).listState.scrollToItem(0)
            }

            is HomeAction.ShowFeedErrorSnackBar -> viewModelScope.launch {
                snackBarHostState.showSnackbar(
                    action.errorString
                )
            }

            is HomeAction.StopAll -> stopAll()
        }
    }

    private fun stopAll() {
        loaderJob.cancel()
        fromLink = true
        _homeScreenState.update { it.copy(isLoading = false) }
    }

    private suspend fun loadSearchResults(query: String) {
        val q = query.trim()
        if (q.isNotEmpty()) {
            try {
                val prefixSearchResults = wikipediaRepository.getPrefixSearchResults(q)
                _appSearchBarState.update { currentState ->
                    currentState.copy(
                        prefixSearchResults = prefixSearchResults.query.pages.sortedBy { it.index }
                    )
                }

                val searchResults = wikipediaRepository.getSearchResults(q)
                val results = searchResults.query.pages.sortedBy { it.index }
                val resultsParsed = results.map {
                    it.copy(
                        snippet = it.snippet.replace("<span.+?(?<!/)>".toRegex(), "<b>")
                            .replace("</span>", "</b>"),
                        titleSnippet = it.titleSnippet.replace("<span.+?(?<!/)>".toRegex(), "<b>")
                            .replace("</span>", "</b>")
                    )
                }
                _appSearchBarState.update { currentState ->
                    currentState.copy(
                        searchResults = resultsParsed
                    )
                }
            } catch (_: Exception) {
                _appSearchBarState.update { currentState ->
                    currentState.copy(
                        prefixSearchResults = null,
                        searchResults = null
                    )
                }
            }
        } else clearSearchResults()
    }

    private fun clearSearchResults() {
        _appSearchBarState.update { currentState ->
            currentState.copy(prefixSearchResults = emptyList(), searchResults = emptyList())
        }
    }

    private fun loadSearchResultsDebounced(query: String) {
        searchDebounceJob?.cancel()
        searchDebounceJob = viewModelScope.launch {
            delay(250)
            loadSearchResults(query)
        }
    }

    private fun loadSearch(
        query: String?,
        lang: String? = null,
        random: Boolean = false,
        listStatePair: Pair<Int, Int>? = null
    ) {
        val q = query?.trim() ?: " "
        if (q != "") {
            viewModelScope.launch(Dispatchers.IO) {
                var setLang = preferencesState.value.lang
                try {
                    if (lang != null) {
                        interceptor.setHost("$lang.wikipedia.org")
                        setLang = lang
                    }
                    _homeScreenState.update { currentState ->
                        currentState.copy(isLoading = true, loadingProgress = null)
                    }
                    if (!random && listStatePair == null && preferencesState.value.searchHistory) {
                        appDatabaseRepository.insertSearchHistory(
                            SearchHistoryItem(
                                query = q,
                                lang = setLang
                            )
                        )
                    }
                    if (!random) {
                        loadSearchResults(q)
                        if (appSearchBarState.value.prefixSearchResults != null && appSearchBarState.value.searchResults != null)
                            loadPage(
                                title = if (appSearchBarState.value.prefixSearchResults!!.isEmpty())
                                    appSearchBarState.value.searchResults!![0].title
                                else appSearchBarState.value.prefixSearchResults!![0].title,
                                lang = setLang
                            )
                        else throw NetworkException()
                    } else
                        loadPage(title = null, random = true)
                } catch (e: Exception) {
                    if (e is NetworkException) {
                        backStack.add(
                            HomeSubscreen.Article(
                                title = "Error",
                                extract = listOf(
                                    "An error occurred :(\n" +
                                            "Please check your internet connection"
                                ).map { parseWikitext(it) },
                                photo = null,
                                photoDesc = null,
                                langs = null,
                                currentLang = setLang,
                                pageId = null,
                                savedStatus = SavedStatus.NOT_SAVED
                            )
                        )
                        _homeScreenState.update { currentState ->
                            currentState.copy(isLoading = false)
                        }
                    } else {
                        backStack.add(
                            HomeSubscreen.Article(
                                title = "Error",
                                extract = listOf("No search results found for $q").map {
                                    parseWikitext(it)
                                },
                                photo = null,
                                photoDesc = null,
                                langs = null,
                                currentLang = setLang,
                                pageId = null,
                                savedStatus = SavedStatus.NOT_SAVED
                            )
                        )
                        _homeScreenState.update { currentState ->
                            currentState.copy(isLoading = false)
                        }
                    }
                }
            }
        }
    }

    /**
     * Loads page with the given title
     *
     * @param title Page title
     */
    private fun loadPage(
        title: String?,
        lang: String? = null,
        random: Boolean = false,
        replaceBackstackEntry: Boolean = false
    ) {
        loaderJob.cancel()
        viewModelScope.launch(loaderJob + Dispatchers.IO) {
            var setLang = preferencesState.value.lang
            if (title != null || random) {
                try {
                    if (lang != null) {
                        interceptor.setHost("$lang.wikipedia.org")
                        setLang = lang
                    }
                    if (title != null) {
                        lastQuery = Pair(title, setLang)
                    }
                    _homeScreenState.update { currentState ->
                        currentState.copy(isLoading = true, loadingProgress = null)
                    }

                    val apiResponse = when (random) {
                        false -> wikipediaRepository
                            .getPageData(title!!)
                            .query
                            ?.pages?.get(0)

                        else -> wikipediaRepository
                            .getRandomResult()
                            .query
                            ?.pages?.get(0)
                    }

                    if (apiResponse?.title != null)
                        lastQuery = Pair(apiResponse.title, setLang)

                    val extractText = if (apiResponse != null)
                        cleanUpWikitext(wikipediaRepository.getPageContent(apiResponse.title))
                    else ""

                    val saved =
                        if (appDatabaseRepository.isArticleSaved(apiResponse?.pageId ?: 0, setLang))
                            SavedStatus.SAVED
                        else SavedStatus.NOT_SAVED

                    if (apiResponse != null)
                        viewModelScope.launch(Dispatchers.IO) {
                            if (preferencesState.value.browsingHistory)
                                appDatabaseRepository.insertViewHistory(
                                    ViewHistoryItem(
                                        thumbnail = apiResponse.thumbnail?.source,
                                        title = apiResponse.title,
                                        description = apiResponse.description,
                                        lang = setLang
                                    )
                                )
                        }

                    val (parsedExtract, articleSections) = parseArticle(extractText)

                    if (!replaceBackstackEntry) backStack.add(
                        HomeSubscreen.Article(
                            title = apiResponse?.title ?: "Error",
                            photo = apiResponse?.photo,
                            thumbnail = apiResponse?.thumbnail,
                            photoDesc = apiResponse?.description,
                            langs = apiResponse?.langs,
                            currentLang = setLang,
                            pageId = apiResponse?.pageId,
                            savedStatus = saved,
                            extract = parsedExtract,
                            sections = articleSections,
                            initiallyExpanded = preferencesState.value.expandedSections
                        )
                    )
                    else
                        backStack[backStack.lastIndex] = HomeSubscreen.Article(
                            title = apiResponse?.title ?: "Error",
                            photo = apiResponse?.photo,
                            thumbnail = apiResponse?.thumbnail,
                            photoDesc = apiResponse?.description,
                            langs = apiResponse?.langs,
                            currentLang = setLang,
                            pageId = apiResponse?.pageId,
                            savedStatus = saved,
                            extract = parsedExtract,
                            sections = articleSections,
                            initiallyExpanded = preferencesState.value.expandedSections
                        )

                    _homeScreenState.update { currentState ->
                        currentState.copy(isLoading = false)
                    }
                } catch (e: Exception) {
                    Log.e("ViewModel", "Error in fetching results: ${e.message}")
                    e.printStackTrace()
                    backStack.add(
                        HomeSubscreen.Article(
                            title = "Error",
                            extract = if (e.message?.contains("404") == true) {
                                listOf("No article with title $title")
                                    .map { parseWikitext(it) }
                            } else if (e is HttpException) {
                                listOf(
                                    "An error occurred :(\n" +
                                            "Please check your internet connection"
                                ).map { parseWikitext(it) }
                            } else {
                                listOf("An unknown error occured :(\n${e.message} caused by ${e.cause}")
                                    .map { parseWikitext(it) }
                            },
                            langs = null,
                            currentLang = null,
                            photo = null,
                            photoDesc = null,
                            pageId = null,
                            savedStatus = SavedStatus.NOT_SAVED
                        )
                    )
                }

                if (lang != null)
                    preferencesStateMutableFlow.update { currentState ->
                        currentState.copy(lang = lang)
                    }
            } else {
                backStack.add(
                    HomeSubscreen.Article(
                        title = "Error",
                        extract = listOf("Null search query").map { parseWikitext(it) },
                        photo = null,
                        photoDesc = null,
                        langs = null,
                        currentLang = setLang,
                        pageId = null,
                        savedStatus = SavedStatus.NOT_SAVED
                    )
                )
                _homeScreenState.update { currentState ->
                    currentState.copy(isLoading = false)
                }
            }
        }
    }

    private fun reloadPage(
        persistLang: Boolean = false
    ) {
        if (lastQuery != null) {
            if (persistLang)
                loadPage(
                    lastQuery?.first,
                    lang = lastQuery?.second,
                    random = false,
                    replaceBackstackEntry = true
                )
            else
                loadPage(
                    lastQuery?.first,
                    random = false,
                    replaceBackstackEntry = true
                )
        }
    }

    /**
     * Loads feed and updates the back stack
     *
     * If an error is encountered, back stack is set to display the logo instead
     */
    private fun loadFeed() {
        viewModelScope.launch(loaderJob + Dispatchers.IO) {
            if (!preferencesState.value.dataSaver && preferencesState.value.feedEnabled) {
                _homeScreenState.update { currentState ->
                    currentState.copy(isLoading = true, loadingProgress = null)
                }

                try {
                    val feedData = wikipediaRepository.getFeed()
                    val sections = mutableListOf<Pair<Int, FeedSection>>()
                    var currentSection = 0

                    var feed = HomeSubscreen.Feed(
                        tfa = feedData.tfa,
                        mostReadArticles = feedData.mostRead?.articles?.sortedBy { it.rank },
                        image = feedData.image,
                        news = feedData.news,
                        onThisDay = feedData.onThisDay
                    )

                    if (feed.tfa != null) {
                        sections.add(Pair(currentSection, FeedSection.TFA))
                        currentSection++
                    }
                    if (feed.mostReadArticles != null) {
                        sections.add(Pair(currentSection, FeedSection.MOST_READ))
                        currentSection++
                    }
                    if (feed.image != null) {
                        sections.add(Pair(currentSection, FeedSection.IMAGE))
                        currentSection++
                    }
                    if (feed.news != null) {
                        sections.add(Pair(currentSection, FeedSection.NEWS))
                        currentSection++
                    }
                    if (feed.onThisDay != null) {
                        sections.add(Pair(currentSection, FeedSection.ON_THIS_DAY))
                    }

                    feed = feed.copy(sections = sections)

                    backStack[0] = feed
                    if (backStack.size > 1) backStack.removeRange(1, backStack.size)

                    _homeScreenState.update { currentState ->
                        currentState.copy(isLoading = false)
                    }
                } catch (e: Exception) {
                    Log.e("ViewModel", "Error in loading feed: ${e.message}")
                    backStack[0] = HomeSubscreen.Logo
                    _homeScreenState.update { currentState ->
                        currentState.copy(isLoading = false)
                    }
                }
            } else {
                backStack[0] = HomeSubscreen.Logo
            }
        }
    }

    /**
     * Saves the current article to the given directory
     *
     * @return A [WRStatus] enum value indicating the status of the save operation
     */
    private suspend fun saveArticle(
        title: String? = null,
        lang: String? = null
    ): WRStatus {
        val currentLang = lang ?: preferencesState.value.lang
        interceptor.setHost("${currentLang}.wikipedia.org")

        try {
            val lastIndex = backStack.lastIndex

            if (backStack[lastIndex] !is HomeSubscreen.Article) throw TypeCastException("BackStack entry is not an article")

            backStack[lastIndex] =
                (backStack[lastIndex] as HomeSubscreen.Article).copy(savedStatus = SavedStatus.SAVING)

            val pageTitle = title ?: (backStack[lastIndex] as HomeSubscreen.Article).title
            val apiResponse = wikipediaRepository
                .getPageData(pageTitle)

            val apiResponseQuery = apiResponse
                .query
                ?.pages?.get(0)

            if (apiResponseQuery == null) {
                Log.e("ViewModel", "Cannot save article, apiResponse is null")
                interceptor.setHost("${preferencesState.value.lang}.wikipedia.org")
                return WRStatus.NO_SEARCH_RESULT
            }

            val pageContent = wikipediaRepository.getPageContent(apiResponseQuery.title)

            appDatabaseRepository.insertSavedArticle(
                SavedArticle(
                    pageId = apiResponseQuery.pageId ?: 0,
                    lang = currentLang,
                    langName = langCodeToName(currentLang),
                    title = apiResponseQuery.title,
                    thumbnail = apiResponseQuery.thumbnail?.source,
                    description = apiResponseQuery.description,
                    apiResponse = Json.encodeToString(apiResponse),
                    pageContent = pageContent
                )
            )

            backStack[lastIndex] =
                (backStack[lastIndex] as HomeSubscreen.Article).copy(savedStatus = SavedStatus.SAVED)

            return WRStatus.SUCCESS
        } catch (e: Exception) {
            Log.e("ViewModel", "Cannot save article, network error")
            e.printStackTrace()
            if (e !is TypeCastException) backStack[backStack.lastIndex] =
                (backStack.last() as HomeSubscreen.Article).copy(savedStatus = SavedStatus.NOT_SAVED)
            interceptor.setHost("${preferencesState.value.lang}.wikipedia.org")
            return WRStatus.NETWORK_ERROR
        }
    }

    /**
     * Deletes the current article
     *
     * @return A [WRStatus] enum value indicating the status of the delete operation
     */
    private fun deleteArticle(pageId: Int, lang: String): WRStatus {
        viewModelScope.launch(Dispatchers.IO) {
            appDatabaseRepository.deleteSavedArticle(pageId, lang)
            val lastIndex = backStack.lastIndex
            if (backStack[lastIndex] is HomeSubscreen.Article) backStack[lastIndex] =
                (backStack[lastIndex] as HomeSubscreen.Article).copy(savedStatus = SavedStatus.NOT_SAVED)
        }

        return WRStatus.SUCCESS
    }

    private suspend fun loadSavedArticle(pageId: Int, lang: String): WRStatus =
        withContext(Dispatchers.IO) {
            _homeScreenState.update { currentState ->
                currentState.copy(isLoading = true, loadingProgress = null)
            }

            val savedArticle = appDatabaseRepository.getSavedArticle(pageId, lang)

            if (savedArticle != null) {
                val jsonInst = Json { ignoreUnknownKeys = true }
                val apiResponse =
                    jsonInst.decodeFromString<WikiApiPageData>(savedArticle.apiResponse)
                        .query?.pages?.get(0)

                val extractText = cleanUpWikitext(savedArticle.pageContent)

                preferencesStateMutableFlow.update { currentState ->
                    currentState.copy(
                        lang = savedArticle.lang
                    )
                }

                val (parsedExtract, articleSections) = parseArticle(extractText)

                backStack.add(
                    HomeSubscreen.Article(
                        title = apiResponse?.title ?: "Error",
                        photo = apiResponse?.photo,
                        thumbnail = apiResponse?.thumbnail,
                        photoDesc = apiResponse?.description,
                        langs = apiResponse?.langs,
                        currentLang = preferencesState.value.lang,
                        pageId = apiResponse?.pageId,
                        savedStatus = SavedStatus.SAVED,
                        extract = parsedExtract,
                        sections = articleSections,
                        initiallyExpanded = preferencesState.value.expandedSections
                    )
                )

                _homeScreenState.update { currentState ->
                    currentState.copy(
                        isLoading = false
                    )
                }

                return@withContext WRStatus.SUCCESS
            } else return@withContext WRStatus.DATABASE_ERROR
        }

    private suspend fun parseArticle(
        text: String
    ): Pair<List<List<AnnotatedString>>, List<Pair<Int, String>>> {
        val sections = parseSections(text)
        val references = text.buildRefList()
        val headings = ArrayList<Pair<Int, String>>(sections.size / 2)
        val parsed = sections.mapIndexed { index, section ->
            val body = parseWikitext(section, references)
            if (index % 2 == 1) {
                headings.add(index / 2 + 2 to body.joinToString("").parseAsHtml().toString())
            }
            _homeScreenState.update {
                it.copy(loadingProgress = (index + 1).toFloat() / sections.size)
            }
            body
        }
        return parsed to headings
    }

    private suspend fun parseWikitext(
        wikitext: String,
        references: ArticleReferences = ArticleReferences()
    ): List<AnnotatedString> {
        currentCoroutineContext().ensureActive()
        return wikitext.parseArticleSection(
            colorScheme, typography, ::loadPage, preferencesState.value.fontSize, references, ::updateRef
        )
    }

    private fun updateRef(ref: String) {
        _homeScreenState.update { currentState ->
            currentState.copy(
                showRef = true,
                ref = ref.toWikitextAnnotatedString(
                    colorScheme = colorScheme,
                    typography = typography,
                    loadPage = {
                        loadPage(it)
                        hideRef()
                    },
                    fontSize = preferencesState.value.fontSize,
                    showRef = ::updateRef
                )
            )
        }
    }

    private fun hideRef() {
        _homeScreenState.update { currentState ->
            currentState.copy(
                showRef = false
            )
        }
    }

    private fun focusSearchBar() {
        appSearchBarState.value.focusRequester.requestFocus()
    }

    fun removeSearchHistoryItem(item: SearchHistoryItem?) {
        viewModelScope.launch(Dispatchers.IO) {
            if (item != null) appDatabaseRepository.deleteSearchHistory(item)
            else appDatabaseRepository.deleteAllSearchHistory()
        }
    }

    private suspend fun insertUserLanguage(userLanguage: UserLanguage) {
        if (userLanguage.selected) {
            appDatabaseRepository.deselectAllUserLanguages()
            appDatabaseRepository.insertUserLanguage(userLanguage)
            markUserLanguageSelected(userLanguage.lang)
        } else appDatabaseRepository.insertUserLanguage(userLanguage)
    }

    private fun deleteUserLanguage(lang: String) {
        viewModelScope.launch(Dispatchers.IO) {
            appDatabaseRepository.deleteUserLanguage(lang)
        }
    }

    private fun markUserLanguageSelected(lang: String) {
        viewModelScope.launch {
            appDatabaseRepository.deselectAllUserLanguages()
            appDatabaseRepository.markUserLanguageSelected(lang)
        }
        interceptor.setHost("$lang.wikipedia.org")
        preferencesStateMutableFlow.update { currentState ->
            currentState.copy(lang = lang)
        }
        viewModelScope.launch {
            appPreferencesRepository.saveStringPreference("lang", lang)
        }
    }

    private fun updateLanguageSearchStr(str: String) {
        _languageSearchStr.update {
            str
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as WikiReaderApplication)
                val appStatusFlow = application.container.appStatus
                val preferencesStateMutableFlow = application.container.preferencesStateMutableFlow
                val interceptor = application.container.interceptor
                val wikipediaRepository = application.container.wikipediaRepository
                val appPreferencesRepository = application.container.appPreferencesRepository
                val appHistoryRepository = application.container.appDatabaseRepository
                HomeScreenViewModel(
                    appStatusFlow = appStatusFlow,
                    preferencesStateMutableFlow = preferencesStateMutableFlow,
                    interceptor = interceptor,
                    wikipediaRepository = wikipediaRepository,
                    appPreferencesRepository = appPreferencesRepository,
                    appDatabaseRepository = appHistoryRepository
                )
            }
        }
    }
}