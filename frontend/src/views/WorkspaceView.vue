<template>
  <div class="wx-app">
    <aside class="wx-side">
      <div class="wx-brand">
        <img src="/zhixiaoyuan-brand.png" alt="" />
        <b>知校园</b>
      </div>

      <div class="wx-nav">
        <div class="wx-ni" :class="{ on: state.view === 'chat' }" @click="state.view = 'chat'">
          <svg viewBox="0 0 16 16"><path d="M3 3.5h10v7H8l-3 2.5v-2.5H3z" /></svg>
          智能问答
        </div>
        <div class="wx-ni" :class="{ on: state.view === 'ticket' }" @click="state.view = 'ticket'">
          <svg viewBox="0 0 16 16"><rect x="2.5" y="3" width="11" height="10" rx="1.5" /><path d="M5 6.5h6M5 9.5h4" /></svg>
          我的工单
          <span v-if="unreadCount" class="wx-bdg">{{ unreadCount }}</span>
        </div>
        <div class="wx-ni" :class="{ on: state.view === 'map' }" @click="state.view = 'map'">
          <svg viewBox="0 0 16 16"><path d="M2.5 4.2L6 2.8l4 1.4 3.5-1.4v9L10 13.2l-4-1.4-3.5 1.4z" /><path d="M6 2.8v9M10 4.2v9" /></svg>
          校园地图
        </div>
      </div>

      <div class="wx-hr"></div>

      <div class="wx-new" @click="newChat">
        <svg viewBox="0 0 1024 1024"><path d="M480 480H192v64h288v288h64V544h288v-64H544V192h-64v288z" /></svg>
        新对话
      </div>

      <div class="wx-gl">最近对话</div>
      <SessionList />

      <div class="wx-acct" :class="{ open: acctOpen }" @click.stop="onAcct">
        <span class="wx-av">
          <svg width="15" height="15" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4">
            <circle cx="8" cy="6" r="2.4" /><path d="M3.5 13c0-2.2 2-3.6 4.5-3.6s4.5 1.4 4.5 3.6" />
          </svg>
        </span>
        <div>
          <div class="n">{{ auth.user ? (auth.user.realName || '校园用户') : '游客' }}</div>
          <div class="r">{{ auth.user ? (isAdmin ? '管理员 · 学生视图' : '学生账号') : '未登录' }}</div>
        </div>
        <span class="wx-cv">
          <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">
            <path d="M4 6.5l4 4 4-4" />
          </svg>
        </span>
      </div>

      <div v-if="acctOpen" class="wx-menu" @click.stop>
        <template v-if="auth.user">
          <div v-if="isAdmin" class="wx-mi" @click="goAdmin" style="color:#8A4A20;font-weight:500">返回管理端</div>
          <div class="wx-mi" @click="menuAct('guide')">使用指南</div>
          <div class="wx-mi" @click="menuAct('pwd')">修改密码</div>
          <div class="wx-mi" @click="menuAct('code')">领取恢复码</div>
          <div class="wx-mi sep" @click="doLogout">退出登录</div>
        </template>
        <template v-else>
          <div class="wx-mi" @click="goLogin">登录 / 注册</div>
        </template>
      </div>
    </aside>

    <main class="wx-main">
      <div class="wx-top">
        <h1>{{ title }}</h1>
        <div class="sub">{{ sub }}</div>
        <div v-if="state.view === 'chat'" class="wx-acts">
          <!-- 动态模型切换器（严禁硬编码模型名，默认自动跟随已配置的默认供应商模型） -->
          <div v-if="modelCatalog.loaded" class="wx-msel" @click.stop>
            <button
              v-if="modelCatalog.providers.length"
              type="button"
              class="wx-msel-btn"
              :class="{ open: modelMenuOpen }"
              title="切换对话模型（未指定时自动跟随系统默认模型）"
              @click="modelMenuOpen = !modelMenuOpen"
            >
              <ProviderIcon
                :provider-type="activeModelDisplay.providerType"
                :domain="activeModelDisplay.domain"
                :name="activeModelDisplay.providerName"
                :size="18"
              />
              <span class="wx-msel-lbl">{{ activeModelDisplay.label }}</span>
              <svg class="wx-msel-cv" viewBox="0 0 12 12"><path d="M3 4.5l3 3 3-3" /></svg>
            </button>
            <button
              v-else-if="!modelCatalog.configured"
              type="button"
              class="wx-msel-btn warn"
              :title="isAdmin ? '点击前往添加模型供应商' : '暂未配置在线大模型'"
              @click="onUnconfiguredClick"
            >
              <ProviderIcon provider-type="custom" :size="18" />
              <span class="wx-msel-lbl">{{ isAdmin ? '未配置模型 · 去添加' : '离线摘录模式' }}</span>
            </button>

            <div v-if="modelMenuOpen && modelCatalog.providers.length" class="wx-msel-pop" @click.stop>
              <button
                type="button"
                class="wx-msel-opt auto"
                :class="{ on: selectedModel.providerId == null && !selectedModel.model }"
                @click="pickAutoModel"
              >
                <span class="wx-msel-auto-dot">✦</span>
                <span class="wx-msel-opt-main">
                  <b>自动跟随默认</b>
                  <small v-if="modelCatalog.defaultModel">{{ modelCatalog.defaultProviderName }} · {{ modelCatalog.defaultModel }}</small>
                </span>
                <span v-if="selectedModel.providerId == null && !selectedModel.model" class="wx-msel-chk">✓</span>
              </button>

              <div v-for="p in modelCatalog.providers" :key="p.id" class="wx-msel-grp">
                <div class="wx-msel-gh">
                  <ProviderIcon :provider-type="p.providerType" :domain="p.domain" :name="p.name" :size="16" />
                  <span>{{ p.name }}</span>
                  <em v-if="p.isDefault">默认</em>
                </div>
                <button
                  v-for="m in p.models"
                  :key="p.id + ':' + m"
                  type="button"
                  class="wx-msel-opt"
                  :class="{ on: selectedModel.providerId === p.id && selectedModel.model === m }"
                  @click="pickSpecificModel(p.id, m)"
                >
                  <span class="wx-msel-mname">
                    <span v-if="m === p.defaultModel" class="wx-msel-star">★</span>
                    {{ m }}
                  </span>
                  <span v-if="selectedModel.providerId === p.id && selectedModel.model === m" class="wx-msel-chk">✓</span>
                </button>
              </div>

              <div v-if="isAdmin" class="wx-msel-foot">
                <button type="button" @click="goManageProviders(false)">管理模型供应商 →</button>
              </div>
            </div>
          </div>

          <div class="wx-ra" :class="{ on: activeSession && activeSession.star }" title="收藏当前对话" @click="star">
            <svg viewBox="0 0 16 16"><path d="M8 2.5l1.7 3.6 3.8.5-2.8 2.7.7 3.9L8 11.3 4.6 13.2l.7-3.9-2.8-2.7 3.8-.5z" /></svg>
          </div>
          <div class="wx-ra" title="导出对话" @click="exportSession(activeSession)">
            <svg viewBox="0 0 16 16"><path d="M8 2v8M5 5l3-3 3 3M3 11v2.5h10V11" /></svg>
          </div>
          <div class="wx-ra" title="清空对话" @click="clearChat">
            <svg viewBox="0 0 16 16"><path d="M4 8.5l3 3 5-6" /></svg>
          </div>
          <div class="wx-ra" :class="{ on: !showRight }" title="展开 / 收起右侧资料栏" @click="toggleRight">
            <svg viewBox="0 0 16 16"><rect x="2" y="3" width="12" height="10" rx="2" /><path d="M10 3v10" /></svg>
          </div>
        </div>
      </div>

      <div v-if="state.view === 'chat'" class="wx-thread">
        <div
          v-if="modelCatalog.loaded && !modelCatalog.configured && !modelGuideDismissed"
          class="wx-model-guide"
        >
          <ProviderIcon provider-type="custom" :size="24" />
          <div class="wx-model-guide-txt">
            <template v-if="isAdmin">
              <b>尚未配置可用的对话大模型</b>：添加任意 OpenAI 兼容供应商（DeepSeek、通义千问、Kimi、OpenAI 或本地 Ollama）即可开启实时流式问答。
            </template>
            <template v-else>
              <b>暂未配置在线大模型供应商</b>：当前为基础资料摘录模式，如需启用多模型智能对话，请联系管理员在「模型供应商」中配置。
            </template>
          </div>
          <button v-if="isAdmin" type="button" class="wx-model-guide-btn" @click="goManageProviders(true)">
            去添加供应商 →
          </button>
          <button type="button" class="wx-model-guide-x" title="暂不提示" @click="modelGuideDismissed = true">×</button>
        </div>
        <ChatThread :session="activeSession" @ask="ask" @create-ticket="onCreateTicket" />
        <div class="wx-composer">
          <input v-model="draft" placeholder="输入你的校园问题…" @keyup.enter="send" />
          <span class="wx-ic" title="常用问题" @click="sugOpen = true">☺</span>
          <button class="wx-send" :disabled="!draft.trim()" @click="send">
            <svg width="14" height="14" viewBox="0 0 16 16" fill="none" stroke="#fff" stroke-width="1.6">
              <path d="M8 12V4M4.5 7.5L8 4l3.5 3.5" />
            </svg>
          </button>
        </div>
      </div>

      <CampusMapPanel v-else-if="state.view === 'map'" />

      <TicketList v-else />
    </main>

    <aside class="wx-right" :class="{ collapsed: !showRight || state.view !== 'chat' }">
      <div class="wx-card">
        <div class="t">常用资料<span @click="refreshDocs">刷新</span></div>
        <div class="wx-doclist">
          <div v-if="!publicDocs.length" class="wx-docempty">
            {{ docsLoaded ? '登录后可见常用资料' : '加载中…' }}
          </div>
          <div v-for="d in shownDocs" :key="d.id" class="wx-fl" @click="pickDoc(d)">
            <svg class="wx-doc" viewBox="0 0 16 18" fill="none" :stroke="fileColor(d.fileName)" stroke-width="1.4" stroke-linejoin="round" stroke-linecap="round">
              <path d="M3.2 1.6h6.1L13 5.5v10.9H3.2z" />
              <path d="M9.3 1.6v3.9H13" />
              <path d="M5.4 9.2h5.2M5.4 11.8h5.2M5.4 14.4h3.1" opacity="0.5" />
            </svg>
            <span class="dname">{{ cleanDocName(d.fileName) }}</span>
            <span class="dsz" :class="{ hot: d.citeCount > 0 || d.viewCount > 0 }">
              {{ d.citeCount > 0 ? `引用 ${d.citeCount}` : (d.viewCount > 0 ? `查阅 ${d.viewCount}` : (d.sourceSite || d.categoryLabel || '常用')) }}
            </span>
          </div>
        </div>
        <button v-if="publicDocs.length" type="button" class="wx-more-btn" @click="openDocsModal">
          <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round">
            <rect x="2" y="2.5" width="12" height="11" rx="2" />
            <path d="M5 6h6M5 9h6M5 12h3.5" />
          </svg>
          <span>浏览全部资料</span>
          <em class="wx-more-cnt">{{ publicDocs.length }} 份</em>
          <span class="wx-more-arr">→</span>
        </button>
      </div>

      <div class="wx-call" style="margin-bottom: 10px">
        <div class="wx-call-hd">
          <span class="wx-call-ico">
            <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
              <path d="M4 10a6 6 0 1 1 12 0" />
              <rect x="2.5" y="10" width="3" height="5" rx="1.2" />
              <rect x="14.5" y="10" width="3" height="5" rx="1.2" />
              <path d="M16 15v1a2 2 0 0 1-2 2h-3" />
            </svg>
          </span>
          <div>
            <b>复杂的，交给我们</b>
            <span class="wx-call-sub">成绩、学籍与复杂问题人工核实</span>
          </div>
        </div>
        <button type="button" class="wx-call-btn" @click="consult">
          <span>提交人工咨询</span>
          <span class="arr">→</span>
        </button>
      </div>

      <div class="wx-card wx-map-card">
        <div class="t">
          校园地图
          <button type="button" class="wx-map-topbtn" @click="state.view = 'map'">
            <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M2.5 4.2L6 2.8l4 1.4 3.5-1.4v9L10 13.2l-4-1.4-3.5 1.4z" />
              <path d="M6 2.8v9M10 4.2v9" />
            </svg>
            <span>打开大图</span>
            <em class="wx-map-cnt">26处</em>
            <span class="wx-map-arr">→</span>
          </button>
        </div>
        <div class="wx-map-preview" title="点击打开完整校园地图" @click="state.view = 'map'">
          <CampusMapSvg
            :origin-id="asideMapState.originId"
            :target-id="asideMapState.targetId"
            :route-points="asideMapState.points"
            :compact="true"
            :fill-height="true"
          />
        </div>
        <div class="wx-map-foot">
          <span class="wx-map-summary">{{ asideMapState.label }}</span>
          <div class="wx-map-quick">
            <button type="button" @click="ask('从东门怎么去图书馆？')">怎么去图书馆</button>
            <button type="button" @click="ask('菜鸟驿站在哪？')">菜鸟驿站在哪</button>
          </div>
        </div>
      </div>
    </aside>

    <Teleport to="body">
      <div v-if="state.source" class="wx-mask" @click.self="closeSource">
        <div class="wx-dialog">
          <div class="wx-dh">{{ cleanDocName(state.source.file) }}<span class="x" @click="closeSource">×</span></div>
          <div class="wx-db">
            <div v-if="state.source.site || state.source.column || state.source.date || state.source.size || state.source.url" class="wx-meta">
              <span v-if="state.source.site" class="wx-meta-pill">{{ state.source.site }}</span>
              <span v-if="state.source.column">{{ state.source.column }}</span>
              <span v-if="state.source.date">发布于 {{ state.source.date }}</span>
              <span v-if="state.source.size">{{ state.source.size }}</span>
              <a v-if="state.source.url" class="wx-meta-link" :href="state.source.url" target="_blank" rel="noopener">
                <span>查看原网页</span>
                <svg viewBox="0 0 14 14" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M5.5 3.5H3.5a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h6a1 1 0 0 0 1-1v-2" />
                  <path d="M8 2.5h3.5V6M11.5 2.5L6.5 7.5" />
                </svg>
              </a>
            </div>
            <div v-if="state.source.hl" class="wx-hit">相关段落已标出：<b>{{ state.source.hl }}</b></div>
            <div class="wx-body">
              <p v-for="(p, i) in state.source.full" :key="i" v-html="markText(p)"></p>
            </div>
          </div>
          <div class="wx-df">
            <button v-if="sourceMatchedDoc" type="button" class="wx-btn p" @click="openMatchedPdf">查看 PDF 原件</button>
            <button class="wx-btn" @click="closeSource">关闭</button>
          </div>
        </div>
      </div>

      <div v-if="docsModalOpen" class="wx-mask wx-cat-mask" @click.self="closeDocsModal">
        <div class="wx-dialog wx-cat-dialog">
          <template v-if="docPreview">
            <div class="wx-reader-bar">
              <div class="wx-reader-nav">
                <button type="button" class="wx-back-btn" @click="backToCatalog" title="返回校园资料库列表">
                  <span class="wx-back-ico" aria-hidden="true">
                    <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                      <path d="M9.75 3.5L5.25 8l4.5 4.5" />
                    </svg>
                  </span>
                  <span class="wx-back-txt">校园资料库</span>
                </button>
                <span class="wx-crumb-sep" aria-hidden="true">/</span>
                <span class="wx-crumb-cur">{{ parsedDoc.site || docPreview.sourceSite || '文档详情' }}</span>
              </div>
              <div class="wx-reader-tools">
                <div v-if="activeCatalogIndex >= 0 && filteredCatalogDocs.length > 1" class="wx-reader-pager">
                  <button
                    type="button"
                    :disabled="activeCatalogIndex <= 0"
                    @click="stepCatalogDoc(-1)"
                  >
                    <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
                      <path d="M9.5 3.5L5 8l4.5 4.5" />
                    </svg>
                    <span>上一篇</span>
                  </button>
                  <span class="wx-pager-idx">{{ activeCatalogIndex + 1 }} / {{ filteredCatalogDocs.length }}</span>
                  <button
                    type="button"
                    :disabled="activeCatalogIndex >= filteredCatalogDocs.length - 1"
                    @click="stepCatalogDoc(1)"
                  >
                    <span>下一篇</span>
                    <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
                      <path d="M6.5 3.5L11 8l-4.5 4.5" />
                    </svg>
                  </button>
                </div>
                <button type="button" class="wx-close-btn" title="关闭" aria-label="关闭" @click="closeDocsModal">
                  <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round">
                    <path d="M4 4l8 8M12 4l-8 8" />
                  </svg>
                </button>
              </div>
            </div>
            <div ref="readerBodyRef" class="wx-reader-scroll">
              <div class="wx-reader-inner" :class="{ 'is-pdf': docPreview.hasPdf }">
                <h2 class="wx-reader-title">{{ docTitle }}</h2>
                <div class="wx-reader-meta">
                  <span v-if="parsedDoc.site || docPreview.sourceSite" class="wx-meta-pill">{{ parsedDoc.site || docPreview.sourceSite }}</span>
                  <span v-if="parsedDoc.column || docPreview.categoryLabel">{{ parsedDoc.column || docPreview.categoryLabel }}</span>
                  <span v-if="parsedDoc.date">发布于 {{ parsedDoc.date }}</span>
                  <span class="wx-lvl-pill" :class="docPreview.visibility === 'OFFICE' ? 'office' : 'pub'">
                    {{ docPreview.visibility === 'OFFICE' ? '办公信息' : '公开' }}
                  </span>
                  <a v-if="parsedDoc.url" class="wx-meta-link" :href="parsedDoc.url" target="_blank" rel="noopener">
                    <span>查看原网页</span>
                    <svg viewBox="0 0 14 14" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                      <path d="M5.5 3.5H3.5a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h6a1 1 0 0 0 1-1v-2" />
                      <path d="M8 2.5h3.5V6M11.5 2.5L6.5 7.5" />
                    </svg>
                  </a>
                </div>
                <div v-if="docPreview.loading" class="wx-reader-state">正在加载文档正文…</div>
                <div v-else-if="docPreview.error && !docPreview.hasPdf" class="wx-reader-state">{{ docPreview.error }}</div>
                <PdfViewer
                  v-else-if="docPreview.hasPdf"
                  :key="docPreview.id"
                  :src="docPdfSrc"
                  :title="docTitle"
                  class="wx-read-pdf"
                />
                <article v-else class="wx-article wx-reader-article" v-html="parsedDoc.html"></article>
              </div>
            </div>
          </template>

          <template v-else>
            <div class="wx-dh">
              <span>校园资料库</span>
              <span class="wx-cat-cnt">共 {{ filteredCatalogDocs.length }} / {{ publicDocs.length }} 份</span>
              <button type="button" class="wx-close-btn" style="margin-left: auto" title="关闭" aria-label="关闭" @click="closeDocsModal">
                <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round">
                  <path d="M4 4l8 8M12 4l-8 8" />
                </svg>
              </button>
            </div>
            <div class="wx-cat-tools">
              <div class="wx-cat-srch">
                <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5">
                  <circle cx="7" cy="7" r="4.8" />
                  <path d="M10.7 10.7L14 14" stroke-linecap="round" />
                </svg>
                <input v-model="docKw" placeholder="搜索资料名称或来源部门…" />
                <button v-if="docKw" type="button" class="wx-cat-x" title="清空" @click="docKw = ''">×</button>
              </div>
              <div v-if="officeCount > 0" class="wx-cat-lvls" role="group" aria-label="按分级筛选">
                <button type="button" :class="{ on: !docLevelFilter }" @click="docLevelFilter = ''">全部</button>
                <button type="button" :class="{ on: docLevelFilter === 'PUBLIC' }" @click="docLevelFilter = 'PUBLIC'">公开 {{ publicCount }}</button>
                <button type="button" :class="{ on: docLevelFilter === 'OFFICE' }" @click="docLevelFilter = 'OFFICE'">办公信息 {{ officeCount }}</button>
              </div>
              <div class="wx-sel" @click.stop>
                <button
                  type="button"
                  class="wx-sel-btn"
                  :class="{ open: docSiteMenuOpen }"
                  aria-label="按来源部门筛选"
                  @click="docSiteMenuOpen = !docSiteMenuOpen"
                >
                  <span>{{ docSiteFilter || '全部部门' }}</span>
                  <svg viewBox="0 0 12 12"><path d="M3 4.5l3 3 3-3" /></svg>
                </button>
                <div v-if="docSiteMenuOpen" class="wx-sel-pop" @click.stop>
                  <button
                    type="button"
                    class="wx-sel-opt"
                    :class="{ on: !docSiteFilter }"
                    @click="docSiteFilter = ''; docSiteMenuOpen = false"
                  >
                    <span>全部部门</span>
                    <span class="wx-sel-r">
                      <em>{{ publicDocs.length }}</em>
                      <i v-if="!docSiteFilter" class="wx-sel-chk">✓</i>
                    </span>
                  </button>
                  <button
                    v-for="s in catalogSites"
                    :key="s.site"
                    type="button"
                    class="wx-sel-opt"
                    :class="{ on: docSiteFilter === s.site }"
                    @click="docSiteFilter = s.site; docSiteMenuOpen = false"
                  >
                    <span>{{ s.site }}</span>
                    <span class="wx-sel-r">
                      <em>{{ s.count }}</em>
                      <i v-if="docSiteFilter === s.site" class="wx-sel-chk">✓</i>
                    </span>
                  </button>
                </div>
              </div>
            </div>
            <div class="wx-cat-tabs" role="tablist" aria-label="按分类筛选">
              <button type="button" class="wx-cat-tab" :class="{ on: !docCatFilter }" @click="docCatFilter = ''">
                全部 <span>{{ publicDocs.length }}</span>
              </button>
              <button
                v-for="tab in catalogCategories"
                :key="tab.code"
                type="button"
                class="wx-cat-tab"
                :class="{ on: docCatFilter === tab.code }"
                @click="docCatFilter = tab.code"
              >
                {{ tab.label }} <span>{{ tab.count }}</span>
              </button>
            </div>
            <div class="wx-cat-wrap">
              <div class="wx-cat-frame">
                <table class="wx-cat-table">
                  <thead>
                    <tr>
                      <th style="width: 52px; text-align: center">#</th>
                      <th>资料名称</th>
                      <th style="width: 128px">分类</th>
                      <th style="width: 168px">来源部门</th>
                      <th style="width: 96px; text-align: center">分级</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-if="!pagedCatalogDocs.length">
                      <td colspan="5" class="wx-cat-empty">
                        没有符合条件的资料
                        <button type="button" class="wx-cat-reset" @click="resetCatalogFilters">清空筛选条件</button>
                      </td>
                    </tr>
                    <tr v-for="(d, idx) in pagedCatalogDocs" :key="d.id" class="wx-cat-row" @click="pickDoc(d)">
                      <td class="idx">{{ (docPage - 1) * docPageSize + idx + 1 }}</td>
                      <td class="name">
                        <div class="wx-cat-titlecell">
                          <svg class="wx-doc" viewBox="0 0 16 18" fill="none" :stroke="fileColor(d.fileName)" stroke-width="1.4" stroke-linejoin="round" stroke-linecap="round">
                            <path d="M3.2 1.6h6.1L13 5.5v10.9H3.2z" />
                            <path d="M9.3 1.6v3.9H13" />
                            <path d="M5.4 9.2h5.2M5.4 11.8h5.2M5.4 14.4h3.1" opacity="0.5" />
                          </svg>
                          <span class="wx-cat-name" :title="cleanDocName(d.fileName)">{{ cleanDocName(d.fileName) }}</span>
                        </div>
                      </td>
                      <td><span class="wx-cat-pill">{{ d.categoryLabel || '其他' }}</span></td>
                      <td class="site" :title="d.sourceSite || '校级资料'">{{ d.sourceSite || '校级资料' }}</td>
                      <td class="lvl">
                        <span class="wx-lvl-pill" :class="d.visibility === 'OFFICE' ? 'office' : 'pub'">
                          {{ d.visibility === 'OFFICE' ? '办公信息' : '公开' }}
                        </span>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>
            <div class="wx-df wx-cat-foot">
              <span class="wx-cat-pinfo">
                共 {{ filteredCatalogDocs.length }} 份 · 第 {{ docPage }} / {{ docTotalPages }} 页
              </span>
              <div v-if="docTotalPages > 1" class="wx-cat-pager">
                <button type="button" class="pg" :disabled="docPage === 1" title="第一页" @click="docPage = 1">«</button>
                <button type="button" class="pg" :disabled="docPage === 1" title="上一页" @click="docPage--">‹</button>
                <template v-for="item in docPageItems" :key="item">
                  <span v-if="item === '…'" class="pg-gap">…</span>
                  <button v-else type="button" class="pg" :class="{ on: item === docPage }" @click="docPage = item">{{ item }}</button>
                </template>
                <button type="button" class="pg" :disabled="docPage === docTotalPages" title="下一页" @click="docPage++">›</button>
                <button type="button" class="pg" :disabled="docPage === docTotalPages" title="最后一页" @click="docPage = docTotalPages">»</button>
                <span class="wx-cat-jump">
                  跳至
                  <input
                    v-model="docJumpPage"
                    type="text"
                    inputmode="numeric"
                    :placeholder="String(docPage)"
                    @keyup.enter="goDocJumpPage"
                  />
                  页
                  <button type="button" class="pg" @click="goDocJumpPage">跳转</button>
                </span>
              </div>
            </div>
          </template>
        </div>
      </div>

      <div v-if="pwdOpen" class="wx-mask" @click.self="pwdOpen = false">
        <div class="wx-dialog" style="width: 460px">
          <div class="wx-dh">修改登录密码<span class="x" @click="pwdOpen = false">×</span></div>
          <div class="wx-db">
            <p style="font-size: 12.5px; line-height: 1.9; color: #4A453E">
              修改成功后，已有登录会话与恢复码会失效，需使用新密码重新登录。
            </p>
            <input v-model="pwdForm.oldPassword" type="password" class="wx-inp" style="margin-top: 12px" placeholder="当前密码" autocomplete="current-password" />
            <input v-model="pwdForm.newPassword" type="password" class="wx-inp" style="margin-top: 8px" placeholder="新密码（至少 10 个字符）" autocomplete="new-password" />
            <input v-model="pwdForm.confirm" type="password" class="wx-inp" style="margin-top: 8px" placeholder="确认新密码" autocomplete="new-password" />
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="pwdOpen = false">取消</button>
            <button class="wx-btn p" :disabled="pwdBusy" @click="submitPwd">{{ pwdBusy ? '保存中…' : '保存' }}</button>
          </div>
        </div>
      </div>

      <div v-if="consultOpen" class="wx-mask" @click.self="consultOpen = false">
        <div class="wx-dialog" style="width: 500px">
          <div class="wx-dh">提交人工咨询<span class="x" @click="consultOpen = false">×</span></div>
          <div class="wx-db">
            <p style="font-size: 12.5px; line-height: 1.9; color: #4A453E">
              描述你的具体情况，管理员会在 1 个工作日内回复，进度可在「我的工单」查看。
            </p>
            <textarea v-model="consultText" class="wx-ta" style="margin-top: 12px" placeholder="例如：宿舍电费充了两次都没到账，订单号 2026..." maxlength="500"></textarea>
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="consultOpen = false">取消</button>
            <button class="wx-btn p" :disabled="consultBusy" @click="submitConsult">
              {{ consultBusy ? '提交中…' : '提交咨询' }}
            </button>
          </div>
        </div>
      </div>

      <div v-if="recoveryOpen" class="wx-mask" @click.self="recoveryOpen = false">
        <div class="wx-dialog" style="width: 460px">
          <div class="wx-dh">领取恢复码<span class="x" @click="recoveryOpen = false">×</span></div>
          <div class="wx-db">
            <template v-if="!recoveryCode">
              <p style="font-size: 12.5px; line-height: 1.9; color: #4A453E">
                验证当前密码后生成新的恢复码，原恢复码与已有登录会话随即失效。请保存到安全位置，忘记密码时可用一次。
              </p>
              <input v-model="recoveryPwd" type="password" class="wx-inp" placeholder="请输入当前密码" style="margin-top: 12px" />
            </template>
            <template v-else>
              <p style="font-size: 12.5px; line-height: 1.9; color: #4A453E">此恢复码仅此次展示，请妥善保存。</p>
              <div class="wx-code">{{ recoveryCode }}</div>
            </template>
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="recoveryOpen = false">关闭</button>
            <button v-if="!recoveryCode" class="wx-btn p" :disabled="recoveryBusy" @click="doRecovery">
              {{ recoveryBusy ? '生成中…' : '生成恢复码' }}
            </button>
          </div>
        </div>
      </div>

      <div v-if="sugOpen" class="wx-mask" @click.self="sugOpen = false">
        <div class="wx-dialog" style="width: 520px">
          <div class="wx-dh">常用问题<span class="x" @click="sugOpen = false">×</span></div>
          <div class="wx-db" style="display: flex; flex-direction: column; gap: 8px">
            <button v-for="q in suggestions" :key="q" class="wx-btn" style="text-align: left" @click="pickSug(q)">{{ q }}</button>
          </div>
          <div class="wx-df"><button class="wx-btn" @click="sugOpen = false">关闭</button></div>
        </div>
      </div>

      <div v-if="guideOpen" class="wx-mask" @click.self="guideOpen = false">
        <div class="wx-dialog" style="width: 520px">
          <div class="wx-dh">使用指南<span class="x" @click="guideOpen = false">×</span></div>
          <div class="wx-db" style="font-size: 12.5px; line-height: 1.9; color: #4A453E">
            <p><b>1. 直接提问</b>：用一句话描述你的问题，系统会在校内资料中检索并作答。</p>
            <p><b>2. 看引用</b>：点参考资料的文件名可弹出原文，命中段落会标出。</p>
            <p><b>3. 转人工</b>：系统答不上来会自动生成工单，进度在「我的工单」查看。</p>
            <p><b>4. 收藏与导出</b>：右上角星标收藏当前对话，导出按钮可存为 Markdown。</p>
          </div>
          <div class="wx-df"><button class="wx-btn p" @click="guideOpen = false">开始使用</button></div>
        </div>
      </div>

      <div class="wx-toasts">
        <div v-for="t in state.toasts" :key="t.id" class="wx-toast">{{ t.text }}</div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, watch, nextTick, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { auth, logout } from '../auth'
import SessionList from '../components/workspace/SessionList.vue'
import ChatThread from '../components/workspace/ChatThread.vue'
import TicketList from '../components/workspace/TicketList.vue'
import CampusMapPanel from '../components/workspace/CampusMapPanel.vue'
import CampusMapSvg from '../components/workspace/CampusMapSvg.vue'
import PdfViewer from '../components/common/PdfViewer.vue'
import ProviderIcon from '../components/ProviderIcon.vue'
import { detectMapIntent, findShortestPath } from '../utils/campusMapRouter'
import { createTicket } from '../api/ticket'
import { generateRecoveryCode, changePassword } from '../api/auth'
import {
  state, publicDocs, docsLoaded, loadPublicDocs, openPublicDoc, docPreview,
  modelCatalog, selectedModel, loadAvailableModels,
  loadSessions, loadTickets,
  activeSession, waitingCount, unreadCount,
  ask as askAction, newChat, exportSession, toggleStar,
  openSource, closeSource, toast, findDoc
} from '../composables/useWorkspace'
import '../styles/workspace.css'

const router = useRouter()

const cleanDocName = name => String(name || '').replace(/\.(md|txt|pdf|docx?)$/i, '')
const docTitle = computed(() => cleanDocName(docPreview.value?.fileName))
/** 有 PDF 原件的资料直接渲染原件（自建阅读器，浅色、按宽适配），不再展示被拍平的文本。 */
const docPdfSrc = computed(() => (docPreview.value?.hasPdf
  ? `/api/kb/public/documents/${docPreview.value.id}/pdf`
  : ''))
const sourceMatchedDoc = computed(() => {
  const file = state.source?.file
  if (!file) return null
  return publicDocs.value.find(d => d.fileName === file && d.hasPdf) || null
})
function openMatchedPdf() {
  const target = sourceMatchedDoc.value
  if (!target) return
  closeSource()
  openedFromCatalog.value = false
  docsModalOpen.value = true
  openPublicDoc(target)
}

function mergeChunks(chunks) {
  let out = ''
  for (const c of chunks || []) {
    const part = String(c?.content || '').trim()
    if (!part) continue
    if (!out) { out = part; continue }
    let overlap = 0
    const maxLen = Math.min(260, out.length, part.length)
    for (let k = maxLen; k >= 16; k--) {
      if (out.slice(-k) === part.slice(0, k)) { overlap = k; break }
    }
    out += (overlap ? part.slice(overlap) : '\n' + part)
  }
  return out
}

function escapeHtml(s) {
  return String(s || '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

const parsedDoc = computed(() => {
  const raw = mergeChunks(docPreview.value?.chunks)
  if (!raw) return { site: '', column: '', date: '', url: '', html: '' }

  const dateMatch = raw.match(/发布：(\d{4}-\d{2}-\d{2})/)
  const urlMatch = raw.match(/来源：(https?:\/\/\S+)/)
  const colMatch = raw.match(/原栏目：([^/\n]+?)(?=\s*\/\s*站点：|\n|$)/)
  const siteMatch = raw.match(/站点：([^\s/\n]+)/)

  const lines = raw
    .split(/\r?\n/)
    .map(l => l.trim())
    .filter(Boolean)
    .filter(l => {
      if (/^发布：\d{4}-\d{2}-\d{2}/.test(l)) return false
      if (/^原栏目：/.test(l)) return false
      if (/^来源：https?:\/\//.test(l)) return false
      if (/^站点：/.test(l)) return false
      return true
    })

  // 去掉与弹窗标题完全重复的首行标题，避免正文顶部出现两次标题
  if (lines.length) {
    const normalize = s => String(s || '').replace(/^#+\s*/, '').replace(/\s+/g, '')
    if (normalize(lines[0]) === normalize(docTitle.value) || /^#\s+/.test(lines[0])) {
      lines.shift()
    }
  }

  const html = lines.map(line => {
    const safe = escapeHtml(line).replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    if (/^###\s+/.test(line)) return `<h4>${safe.replace(/^###\s+/, '')}</h4>`
    if (/^##?\s+/.test(line)) return `<h3>${safe.replace(/^##?\s+/, '')}</h3>`
    if (/^第[一二三四五六七八九十百\d]+章(\s|$)/.test(line)) return `<h4 class="wx-chap">${safe}</h4>`
    if (/^(第[一二三四五六七八九十百\d]+条)(\s|　)/.test(line)) {
      return `<p>${safe.replace(/^(第[一二三四五六七八九十百\d]+条)/, '<strong>$1</strong>')}</p>`
    }
    if (/^[-•]\s+/.test(line)) return `<p class="wx-li">${safe.replace(/^[-•]\s+/, '')}</p>`
    return `<p>${safe}</p>`
  }).join('')

  return {
    site: siteMatch ? siteMatch[1].trim() : '',
    column: colMatch ? colMatch[1].trim() : '',
    date: dateMatch ? dateMatch[1] : '',
    url: urlMatch ? urlMatch[1] : '',
    html
  }
})
const draft = ref('')
const acctOpen = ref(false)
const modelMenuOpen = ref(false)
const modelGuideDismissed = ref(false)
const sugOpen = ref(false)
const guideOpen = ref(false)
// 右侧资料栏默认展开，用户可手动收起
const showRight = ref(true)
const recoveryOpen = ref(false)
const recoveryPwd = ref('')
const recoveryCode = ref('')
const recoveryBusy = ref(false)
const consultOpen = ref(false)
const consultText = ref('')
const consultBusy = ref(false)
const pwdOpen = ref(false)
const pwdForm = ref({ oldPassword: '', newPassword: '', confirm: '' })
const pwdBusy = ref(false)

const suggestions = [
  '图书馆阅览区周末开放到几点？',
  '宿舍电费怎么充值？',
  '课程重修怎么报名？',
  '在读证明怎么办理？'
]

const publicCount = computed(() => publicDocs.value.filter(d => (d.visibility || 'PUBLIC') === 'PUBLIC').length)
const officeCount = computed(() => publicDocs.value.filter(d => d.visibility === 'OFFICE').length)
const title = computed(() => {
  if (state.view === 'map') return '校园地图'
  return state.view === 'chat' ? '智能问答' : '我的工单'
})
const asideMapState = computed(() => {
  const msgs = activeSession.value?.msgs || []
  let originId = ''
  let targetId = ''
  for (let i = msgs.length - 1; i >= 0; i--) {
    const m = msgs[i]
    if (m.role === 'ai' && typeof m.shown !== 'string' && !m.error) {
      const intent = detectMapIntent(m.question || '', m.answer || m.text || '')
      if (intent?.mode === 'route') {
        originId = intent.originId
        targetId = intent.targetId
        break
      }
    }
  }
  const route = originId && targetId ? findShortestPath(originId, targetId) : null
  return {
    originId,
    targetId,
    points: route ? route.points : [],
    label: route
      ? `${route.origin.shortName} → ${route.target.shortName} · 约 ${route.distanceMeters} 米`
      : '武汉文理学院（武湖校区）· 静态导览图'
  }
})
const sub = computed(() => {
  if (state.view === 'map') return '武汉文理学院（武湖校区）· 静态矢量导览与步行路线规划'
  if (state.view !== 'chat') return `共 ${state.tickets.length} 个工单 · ${waitingCount.value} 个待处理`
  if (!publicDocs.value.length) return '基于校级资料作答，结论可溯源'
  return auth.user
    ? `基于 ${publicDocs.value.length} 份可见资料作答（公开 ${publicCount.value} · 办公 ${officeCount.value}），结论可溯源`
    : `基于 ${publicDocs.value.length} 份公开资料作答，结论可溯源`
})

const shownDocs = computed(() => publicDocs.value.slice(0, 4))

// 校园资料库弹出表格状态与筛选
const docsModalOpen = ref(false)
const readerBodyRef = ref(null)
const openedFromCatalog = ref(false)
const docKw = ref('')
const docLevelFilter = ref('')
const docSiteFilter = ref('')
const docCatFilter = ref('')
const docPage = ref(1)
const docPageSize = 10

watch(() => auth.user?.id, () => { loadPublicDocs(); loadAvailableModels() })

const activeModelDisplay = computed(() => {
  if (selectedModel.providerId != null && selectedModel.model) {
    const p = modelCatalog.providers.find(x => x.id === selectedModel.providerId)
    return {
      providerType: p?.providerType || 'custom',
      domain: p?.domain || '',
      providerName: p?.name || '',
      label: selectedModel.model
    }
  }
  const defP = modelCatalog.providers.find(x => x.id === modelCatalog.defaultProviderId) || modelCatalog.providers[0]
  return {
    providerType: defP?.providerType || modelCatalog.defaultProviderType || 'custom',
    domain: defP?.domain || '',
    providerName: defP?.name || modelCatalog.defaultProviderName || '',
    label: modelCatalog.defaultModel ? `默认 · ${modelCatalog.defaultModel}` : '自动跟随默认'
  }
})

function pickAutoModel() {
  selectedModel.providerId = null
  selectedModel.model = ''
  modelMenuOpen.value = false
}

function pickSpecificModel(providerId, model) {
  selectedModel.providerId = providerId
  selectedModel.model = model
  modelMenuOpen.value = false
}

function goManageProviders(openAdd = false) {
  modelMenuOpen.value = false
  router.push(openAdd ? '/admin?view=providers&action=add' : '/admin?view=providers')
}

function onUnconfiguredClick() {
  if (isAdmin.value) {
    goManageProviders(true)
  } else {
    modelGuideDismissed.value = false
  }
}

const catalogSites = computed(() => {
  const counts = new Map()
  for (const d of publicDocs.value) {
    const s = (d.sourceSite || '').trim()
    if (!s) continue
    counts.set(s, (counts.get(s) || 0) + 1)
  }
  return [...counts.entries()]
    .sort((a, b) => b[1] - a[1])
    .map(([site, count]) => ({ site, count }))
})

const catalogCategories = computed(() => {
  const map = new Map()
  for (const d of publicDocs.value) {
    const code = d.category || 'OTHER'
    const label = d.categoryLabel || '其他'
    const prev = map.get(code)
    map.set(code, { code, label, count: (prev?.count || 0) + 1 })
  }
  return [...map.values()].sort((a, b) => b.count - a.count)
})

const filteredCatalogDocs = computed(() => {
  const kw = docKw.value.trim().toLowerCase()
  return publicDocs.value.filter(d => {
    if (docLevelFilter.value && (d.visibility || 'PUBLIC') !== docLevelFilter.value) return false
    if (docSiteFilter.value && (d.sourceSite || '') !== docSiteFilter.value) return false
    if (docCatFilter.value && (d.category || 'OTHER') !== docCatFilter.value) return false
    if (kw) {
      const name = cleanDocName(d.fileName).toLowerCase()
      const site = (d.sourceSite || '').toLowerCase()
      if (!name.includes(kw) && !site.includes(kw)) return false
    }
    return true
  })
})

const docTotalPages = computed(() => Math.max(1, Math.ceil(filteredCatalogDocs.value.length / docPageSize)))
const pagedCatalogDocs = computed(() => {
  const p = Math.min(docPage.value, docTotalPages.value)
  return filteredCatalogDocs.value.slice((p - 1) * docPageSize, p * docPageSize)
})

const docPageItems = computed(() => {
  const total = docTotalPages.value
  const cur = docPage.value
  if (total <= 7) return Array.from({ length: total }, (_, i) => i + 1)
  const items = [1]
  if (cur > 3) items.push('…')
  for (let p = Math.max(2, cur - 1); p <= Math.min(total - 1, cur + 1); p++) items.push(p)
  if (cur < total - 2) items.push('…')
  items.push(total)
  return items
})

watch([docKw, docLevelFilter, docSiteFilter, docCatFilter], () => { docPage.value = 1 })

const docSiteMenuOpen = ref(false)

function resetCatalogFilters() {
  docKw.value = ''
  docLevelFilter.value = ''
  docSiteFilter.value = ''
  docCatFilter.value = ''
  docSiteMenuOpen.value = false
  docPage.value = 1
}

const docJumpPage = ref('')
function goDocJumpPage() {
  const n = parseInt(docJumpPage.value, 10)
  if (Number.isNaN(n)) return
  docPage.value = Math.min(docTotalPages.value, Math.max(1, n))
  docJumpPage.value = ''
}

function openDocsModal() {
  docPreview.value = null
  openedFromCatalog.value = true
  docPage.value = 1
  docJumpPage.value = ''
  docSiteMenuOpen.value = false
  docsModalOpen.value = true
}

function closeDocsModal() {
  docsModalOpen.value = false
  docPreview.value = null
  docSiteMenuOpen.value = false
}

function backToCatalog() {
  docPreview.value = null
  openedFromCatalog.value = true
}

const activeCatalogIndex = computed(() => {
  if (!docPreview.value?.id) return -1
  return filteredCatalogDocs.value.findIndex(d => d.id === docPreview.value.id)
})

function stepCatalogDoc(delta) {
  const cur = activeCatalogIndex.value
  if (cur < 0) return
  const next = cur + delta
  if (next < 0 || next >= filteredCatalogDocs.value.length) return
  pickDoc(filteredCatalogDocs.value[next])
}

const COLORS = { txt: '#6E6961', pdf: '#B0442E', doc: '#8A5A2E', docx: '#8A5A2E', xlsx: '#4F7D4D' }
const fileColor = name => COLORS[String(name).split('.').pop().toLowerCase()] || '#6E6961'

const esc = s => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
function markText(p) {
  const item = state.source
  if (!item) return esc(p)
  const html = esc(p)
  const hit = esc(item.hl)
  return html.includes(hit) ? html.replace(hit, '<mark>' + hit + '</mark>') : html
}

async function onCreateTicket(m) {
  if (!m?.messageId) {
    toast('提交工单需要先登录')
    router.push('/login?redirect=/workspace')
    return
  }
  try {
    await createTicket({
      title: (m.question || '问答转人工').slice(0, 40),
      content: m.question || '学生从问答页提交工单',
      messageId: m.messageId
    })
    await loadTickets()
    state.view = 'ticket'
    toast('已提交工单，可在「我的工单」查看')
  } catch (e) {
    toast(e.message || '提交失败')
  }
}

function send() {
  const q = draft.value.trim()
  if (!q) return
  askAction(q)
  draft.value = ''
}
const ask = q => { askAction(q); state.view = 'chat' }

async function star() {
  if (!activeSession.value) { toast('先开始一轮对话再收藏'); return }
  const on = !activeSession.value.star
  try {
    await toggleStar(activeSession.value)
    toast(on ? '已收藏到最近对话' : '已取消收藏')
  } catch (e) {
    toast(e.message || '收藏失败')
  }
}

function clearChat() {
  if (activeSession.value) activeSession.value.msgs = []
  toast('对话已清空')
}

const toggleRight = () => { showRight.value = !showRight.value }
const toggleDocs = () => {
  state.docsExpanded = !state.docsExpanded
  if (state.docsExpanded) showRight.value = true
}

function pickDoc(doc) {
  if (!doc) return
  if (!docsModalOpen.value) {
    openedFromCatalog.value = false
    docsModalOpen.value = true
  } else {
    openedFromCatalog.value = true
  }
  openPublicDoc(doc)
  doc.viewCount = (doc.viewCount || 0) + 1
  nextTick(() => {
    readerBodyRef.value?.scrollTo({ top: 0 })
  })
}

function refreshDocs() {
  loadPublicDocs()
  toast('资料列表已刷新')
}

function pickSug(q) {
  sugOpen.value = false
  ask(q)
}

function consult() {
  if (!auth.user) { toast('提交咨询需要先登录'); router.push('/login?redirect=/workspace'); return }
  consultText.value = ''
  consultOpen.value = true
}

async function submitConsult() {
  const text = consultText.value.trim()
  if (!text) { toast('请描述你的问题'); return }
  consultBusy.value = true
  try {
    await createTicket({ title: text.slice(0, 40), content: text })
    consultOpen.value = false
    await loadTickets()
    state.view = 'ticket'
    toast('咨询已提交，可在「我的工单」查看进度')
  } catch (e) {
    toast(e.message || '提交失败')
  } finally {
    consultBusy.value = false
  }
}

const isAdmin = computed(() => auth.user?.role === 'ADMIN')

function goAdmin() {
  acctOpen.value = false
  router.push('/admin')
}

async function submitPwd() {
  const f = pwdForm.value
  if (!f.oldPassword || !f.newPassword) { toast('请填写完整'); return }
  if (f.newPassword.length < 10) { toast('新密码至少 10 个字符'); return }
  if (f.newPassword !== f.confirm) { toast('两次输入的新密码不一致'); return }
  pwdBusy.value = true
  try {
    await changePassword({ oldPassword: f.oldPassword, newPassword: f.newPassword })
    pwdOpen.value = false
    toast('密码已修改，请重新登录')
    setTimeout(async () => {
      try { await logout() } catch { /* 忽略 */ }
      router.replace('/login')
    }, 900)
  } catch (e) {
    toast(e.message || '修改失败')
  } finally {
    pwdBusy.value = false
  }
}

function onAcct() {
  if (!auth.user) { goLogin(); return }
  acctOpen.value = !acctOpen.value
}

function goLogin() {
  acctOpen.value = false
  router.push('/login?redirect=/workspace')
}

async function doLogout() {
  acctOpen.value = false
  try {
    await logout()
    toast('已退出登录')
    router.replace('/login')
  } catch (e) {
    toast('退出失败，请稍后重试')
  }
}

async function doRecovery() {
  if (!recoveryPwd.value) { toast('请输入当前密码'); return }
  recoveryBusy.value = true
  try {
    const code = await generateRecoveryCode(recoveryPwd.value)
    recoveryCode.value = code?.recoveryCode || code
    recoveryPwd.value = ''
  } catch (e) {
    toast(e.message || '生成失败')
  } finally {
    recoveryBusy.value = false
  }
}

function menuAct(act) {
  acctOpen.value = false
  if (act === 'guide') guideOpen.value = true
  if (act === 'pwd') {
    pwdForm.value = { oldPassword: '', newPassword: '', confirm: '' }
    pwdOpen.value = true
  }
  if (act === 'code') {
    recoveryPwd.value = ''
    recoveryCode.value = ''
    recoveryOpen.value = true
  }
}

const closeAcctMenu = () => {
  acctOpen.value = false
  docSiteMenuOpen.value = false
  modelMenuOpen.value = false
}
const onEscKey = e => {
  if (e.key !== 'Escape') return
  if (modelMenuOpen.value) { modelMenuOpen.value = false; return }
  if (docPreview.value && docsModalOpen.value) {
    if (openedFromCatalog.value) backToCatalog()
    else closeDocsModal()
    return
  }
  if (state.source) { closeSource(); return }
  if (docSiteMenuOpen.value) { docSiteMenuOpen.value = false; return }
  if (docsModalOpen.value) closeDocsModal()
}

onMounted(() => {
  loadPublicDocs()
  loadAvailableModels()
  loadSessions()
  if (auth.user) loadTickets()
  document.addEventListener('click', closeAcctMenu)
  document.addEventListener('keydown', onEscKey)
  const p = new URLSearchParams(location.search)
  if (p.get('view') === 'ticket') state.view = 'ticket'
  const auto = p.get('auto')
  if (auto) setTimeout(() => askAction(auto), 300)
})
onBeforeUnmount(() => {
  document.removeEventListener('click', closeAcctMenu)
  document.removeEventListener('keydown', onEscKey)
})
</script>

<style scoped>
.wx-map-card {
  gap: 6px;
  flex-shrink: 0;
  margin-bottom: 0;
}

.wx-map-topbtn {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 8px;
  border-radius: 7px;
  border: 1px solid #eae2d5;
  background: #faf7f1;
  color: #52463a;
  font-size: 11px;
  font-weight: 500;
  font-family: inherit;
  cursor: pointer;
  transition: background 0.15s, border-color 0.15s, color 0.15s;
}

.wx-map-topbtn svg {
  width: 12px;
  height: 12px;
  color: #9a7452;
  flex-shrink: 0;
}

.wx-map-cnt {
  font-style: normal;
  font-size: 10px;
  color: #8a4a20;
  background: #f5e7d6;
  padding: 1px 6px;
  border-radius: 999px;
  font-weight: 600;
}

.wx-map-arr {
  color: #9a7452;
  font-size: 11px;
  transition: transform 0.15s;
}

.wx-map-topbtn:hover {
  background: #f6ece4;
  border-color: #dfc5a8;
  color: #7c3f17;
}

.wx-map-topbtn:hover .wx-map-arr {
  transform: translateX(2px);
}

.wx-map-preview {
  width: 100%;
  aspect-ratio: 1000 / 620;
  min-height: 130px;
  flex-shrink: 0;
  border: 1px solid #eae2d5;
  border-radius: 8px;
  overflow: hidden;
  cursor: pointer;
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}

.wx-map-preview:hover {
  border-color: #dfc5a8;
  box-shadow: 0 3px 10px rgba(138, 74, 32, 0.08);
}

.wx-map-foot {
  display: flex;
  flex-direction: column;
  gap: 7px;
  margin-top: 8px;
}

.wx-map-summary {
  font-size: 11.5px;
  color: #5c5449;
  font-weight: 500;
}

.wx-map-quick {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.wx-map-quick button {
  border: 1px solid #eae2d5;
  background: #faf7f1;
  color: #52463a;
  border-radius: 999px;
  padding: 3px 10px;
  font-size: 11px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.wx-map-quick button:hover {
  border-color: #dfc5a8;
  background: #f6ece4;
  color: #7c3f17;
}

/* 顶部动态模型切换器与未配置引导条 */
.wx-msel {
  position: relative;
  margin-right: 4px;
}
.wx-msel-btn {
  height: 30px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 0 10px 0 6px;
  border-radius: 999px;
  border: 1px solid var(--wx-line);
  background: #FCFBF7;
  color: #3A3630;
  font-size: 11.5px;
  font-family: inherit;
  cursor: pointer;
  transition: border-color .14s, background .14s;
}
.wx-msel-btn:hover,
.wx-msel-btn.open {
  border-color: #D7C2A8;
  background: #FAF3EA;
  color: #8A4A20;
}
.wx-msel-btn.warn {
  border-style: dashed;
  border-color: #DFC6A6;
  background: #FDF8F1;
  color: #8A4A20;
}
.wx-msel-lbl {
  max-width: 190px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
}
.wx-msel-cv {
  width: 12px;
  height: 12px;
  stroke: currentColor;
  fill: none;
  stroke-width: 1.6;
  stroke-linecap: round;
  stroke-linejoin: round;
  opacity: 0.7;
}
.wx-msel-pop {
  position: absolute;
  top: calc(100% + 6px);
  right: 0;
  width: 278px;
  max-height: 360px;
  overflow-y: auto;
  background: #FFFFFF;
  border: 1px solid var(--wx-line);
  border-radius: 10px;
  box-shadow: 0 12px 30px rgba(30, 22, 14, 0.13);
  padding: 6px;
  z-index: 65;
}
.wx-msel-grp {
  border-top: 1px solid var(--wx-line2);
  margin-top: 5px;
  padding-top: 5px;
}
.wx-msel-gh {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 8px;
  font-size: 11px;
  color: var(--wx-ink3);
  font-weight: 500;
}
.wx-msel-gh em {
  margin-left: auto;
  font-style: normal;
  font-size: 10px;
  color: #8A4A20;
  background: #F6E7D5;
  padding: 1px 6px;
  border-radius: 999px;
}
.wx-msel-opt {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 9px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: #3A3630;
  font-size: 12px;
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: background .12s;
}
.wx-msel-opt:hover {
  background: var(--wx-s2);
}
.wx-msel-opt.on {
  background: #F7EEE4;
  color: #8A4A20;
  font-weight: 600;
}
.wx-msel-auto-dot {
  color: #B4652F;
  font-size: 12px;
  flex-shrink: 0;
}
.wx-msel-opt-main {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1;
}
.wx-msel-opt-main b {
  font-size: 12px;
  font-weight: 600;
}
.wx-msel-opt-main small {
  font-size: 10.5px;
  color: var(--wx-ink3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.wx-msel-mname {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11.5px;
}
.wx-msel-star {
  color: #C46B24;
  margin-right: 3px;
}
.wx-msel-chk {
  margin-left: auto;
  color: #8A4A20;
  font-size: 12px;
}
.wx-msel-foot {
  border-top: 1px solid var(--wx-line2);
  margin-top: 6px;
  padding-top: 6px;
}
.wx-msel-foot button {
  width: 100%;
  padding: 6px 8px;
  border-radius: 6px;
  border: none;
  background: #FAF6F0;
  color: #8A4A20;
  font-size: 11.5px;
  font-weight: 500;
  font-family: inherit;
  cursor: pointer;
}
.wx-msel-foot button:hover {
  background: #F4E7D7;
}

.wx-model-guide {
  max-width: 980px;
  width: 100%;
  margin: 0 auto 14px;
  padding: 10px 14px;
  border-radius: 10px;
  border: 1px solid #EBDAC5;
  background: #FDF8F1;
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}
.wx-model-guide-txt {
  flex: 1;
  min-width: 0;
  font-size: 12px;
  line-height: 1.6;
  color: #5C4631;
}
.wx-model-guide-txt b {
  color: #8A4A20;
  font-weight: 600;
}
.wx-model-guide-btn {
  flex-shrink: 0;
  border: none;
  border-radius: 7px;
  background: var(--wx-acc);
  color: #FFFFFF;
  font-size: 11.5px;
  font-weight: 500;
  font-family: inherit;
  padding: 6px 12px;
  cursor: pointer;
  transition: background .14s;
}
.wx-model-guide-btn:hover {
  background: #9E5221;
}
.wx-model-guide-x {
  flex-shrink: 0;
  border: none;
  background: transparent;
  color: #9C958B;
  font-size: 16px;
  cursor: pointer;
  padding: 0 4px;
  line-height: 1;
}
.wx-model-guide-x:hover {
  color: #5C4631;
}
</style>
