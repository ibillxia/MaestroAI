# MaestroAI 音乐 API 调研

## 需求

MaestroAI 作为演示 Demo，需要免费、无需认证的音乐 API，提供：
- 歌曲搜索（关键词 → 歌曲列表）
- 歌曲信息（名称、歌手、专辑、封面图）
- 可播放的音频 URL（至少试听片段）

---

## 方案对比

| API | 免费 | 无需 Key | 搜索 | 封面图 | 可播放 URL | 中文歌曲 | 推荐 |
|-----|------|----------|------|--------|------------|----------|------|
| **iTunes Search API** | Yes | Yes | Yes | Yes | 30s 预览 | 丰富 | **主选** |
| **Deezer API** | Yes | Yes | Yes | Yes | 30s 预览 | 一般 | **备选** |
| NeteaseCloudMusicApi | Yes | Yes | Yes | Yes | 完整播放 | 丰富 | 需自部署,不稳定 |
| Last.fm API | Yes | 需 Key | Yes | Yes | 无 | 一般 | 不适合 |
| Spotify Web API | Yes | 需 OAuth | Yes | Yes | 30s 预览 | 丰富 | 流程重 |
| MusicBrainz | Yes | Yes | Yes | 无 | 无 | 一般 | 不适合 |
| JioSaavn (非官方) | Yes | Yes | Yes | Yes | 完整播放 | 无 | 仅印度音乐 |

---

## 主选: iTunes Search API

### 基本信息

- **Base URL**: `https://itunes.apple.com`
- **认证**: 无需任何 API Key
- **速率限制**: 约 20 次/分钟（对 Demo 足够）
- **响应格式**: JSON
- **特点**: Apple 官方维护，稳定可靠，中文歌曲覆盖好

### 核心接口

#### 搜索歌曲
```
GET https://itunes.apple.com/search?term={关键词}&media=music&limit=20&country=cn
```

**参数**:
| 参数 | 说明 | 示例 |
|------|------|------|
| `term` | 搜索关键词 (URL编码) | `周杰伦`, `jazz+coffee` |
| `media` | 媒体类型 | `music` |
| `limit` | 返回数量 (1-200) | `20` |
| `country` | 国家/地区 | `cn` (中国), `us` (美国) |
| `lang` | 语言 | `zh_cn`, `en_us` |
| `entity` | 实体类型 | `song`, `album`, `musicArtist` |

**响应示例**:
```json
{
  "resultCount": 2,
  "results": [
    {
      "trackId": 536115368,
      "trackName": "晴天",
      "artistName": "周杰伦",
      "collectionName": "叶惠美",
      "artworkUrl100": "https://is1-ssl.mzstatic.com/.../100x100bb.jpg",
      "previewUrl": "https://audio-ssl.itunes.apple.com/.../mzaf_xxx.m4a",
      "trackTimeMillis": 269747,
      "releaseDate": "2003-07-31T07:00:00Z",
      "primaryGenreName": "国语流行"
    }
  ]
}
```

**关键字段映射** (→ Song 模型):
| iTunes 字段 | Song 字段 | 说明 |
|------------|-----------|------|
| `trackId` | `id` | 唯一 ID |
| `trackName` | `name` | 歌曲名 |
| `artistName` | `artist` | 歌手名 |
| `collectionName` | `album` | 专辑名 |
| `artworkUrl100` | `coverUrl` | 封面图 (可替换为更大尺寸) |
| `previewUrl` | `url` | **30秒预览 m4a** (直接可播放!) |
| `trackTimeMillis` | `duration` | 时长毫秒 |

**封面图技巧**: 将 URL 中的 `100x100bb` 替换为 `600x600bb` 可获取高清封面。

#### 按流派浏览
```
GET https://itunes.apple.com/search?term=pop&genreId=14&media=music&country=cn&limit=20
```

常用 `genreId`:
| ID | 流派 |
|----|------|
| 14 | Pop |
| 11 | Jazz |
| 12 | Latin |
| 7 | Electronic |
| 6 | Country |
| 15 | R&B/Soul |
| 21 | Rock |
| 17 | Dance |
| 18 | Hip-Hop/Rap |

---

## 备选: Deezer API

### 基本信息

- **Base URL**: `https://api.deezer.com`
- **认证**: 无需 API Key（基础搜索）
- **速率限制**: 50 次/5秒
- **响应格式**: JSON
- **特点**: 法国音乐平台，国际曲库，每首歌都有 30s preview URL

### 核心接口

#### 搜索歌曲
```
GET https://api.deezer.com/search?q={关键词}&limit=20
```

**响应示例**:
```json
{
  "data": [
    {
      "id": 1234567,
      "title": "Dragon Rider",
      "duration": 271,
      "preview": "https://cdns-preview-d.dzcdn.net/.../xxx.mp3",
      "artist": {
        "id": 69175,
        "name": "Jay Chou",
        "picture_medium": "https://..."
      },
      "album": {
        "id": 529060722,
        "title": "Capricorn",
        "cover_medium": "https://..."
      }
    }
  ],
  "total": 274,
  "next": "https://api.deezer.com/search?q=...&index=25"
}
```

**关键字段映射**:
| Deezer 字段 | Song 字段 | 说明 |
|-------------|-----------|------|
| `id` | `id` | 唯一 ID |
| `title` | `name` | 歌曲名 |
| `artist.name` | `artist` | 歌手名 |
| `album.title` | `album` | 专辑名 |
| `album.cover_medium` | `coverUrl` | 专辑封面 |
| `preview` | `url` | **30秒 MP3 预览** |
| `duration` | `duration` | 时长 (秒, 需 ×1000) |

#### 按排行榜浏览
```
GET https://api.deezer.com/chart/0/tracks?limit=20
```

#### 按流派浏览
```
GET https://api.deezer.com/genre
GET https://api.deezer.com/genre/{id}/artists
```

---

## 已淘汰方案

### NeteaseCloudMusicApi (原方案)
- **问题**: Vercel 部署的公共实例不稳定，返回 404
- **原因**: 第三方非官方 API，频繁被封禁
- **结论**: 不适合作为 Demo 的稳定数据源

### Last.fm API
- **问题**: 需要申请 API Key，且不提供音频播放 URL
- **结论**: 只适合获取元数据，不满足播放需求

### Spotify Web API
- **问题**: 需要 OAuth 2.0 认证流程，App 端实现复杂
- **结论**: 对 Demo 来说太重

### MusicBrainz
- **问题**: 纯元数据库，无封面图无音频
- **结论**: 不满足需求

---

## 最终方案

**主选 iTunes Search API + 备选 Deezer API** 的双源架构：

1. 搜索/推荐优先使用 **iTunes** (中文歌曲覆盖更好)
2. iTunes 失败时 fallback 到 **Deezer**
3. 两个 API 都自带 30s 预览 URL，无需额外请求播放链接
4. 两个 API 都无需 API Key，零配置即可使用

### 限制说明
- 试听片段为 30 秒（这是免费 API 的通用限制）
- iTunes 有速率限制 (~20/min)，对 Demo 场景足够
- 中文歌名搜索推荐用 iTunes（Apple Music 中国区覆盖好）
- 英文/国际歌曲搜索两个 API 效果相当

---

## 天气 API (场景分析用)

### wttr.in

- **URL**: `https://wttr.in/{城市}?format=j1`
- **认证**: 无需
- **特点**: 纯文本/JSON 天气，极简
- **响应**: 包含温度、天气描述、湿度、风速等
- **示例**: `https://wttr.in/Beijing?format=j1` → 返回北京当前天气 JSON
