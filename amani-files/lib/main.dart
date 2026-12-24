import 'dart:async';
import 'dart:io';
import 'dart:math';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:just_audio/just_audio.dart';
import 'package:open_filex/open_filex.dart';
import 'package:permission_handler/permission_handler.dart';
import 'package:screen_brightness/screen_brightness.dart';
import 'package:share_plus/share_plus.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:video_player/video_player.dart';
import 'package:volume_controller/volume_controller.dart';

const rootPath = '/storage/emulated/0';
const imageExt = {
  'jpg',
  'jpeg',
  'png',
  'gif',
  'webp',
  'bmp',
  'heic',
  'heif',
  'avif',
};
const videoExt = {
  'mp4',
  'mkv',
  'mov',
  'avi',
  'webm',
  '3gp',
  'm4v',
  'ts',
  'flv',
  'wmv',
};
const audioExt = {'mp3', 'wav', 'm4a', 'aac', 'ogg', 'opus', 'flac', 'amr'};
const docExt = {
  'pdf',
  'doc',
  'docx',
  'xls',
  'xlsx',
  'ppt',
  'pptx',
  'txt',
  'md',
  'rtf',
  'odt',
  'csv',
  'json',
  'zip',
  'rar',
  '7z',
};

String extOf(String p) {
  final n = p.split('/').last;
  final i = n.lastIndexOf('.');
  return i < 0 ? '' : n.substring(i + 1).toLowerCase();
}

String nameOf(String p) =>
    p.split('/').where((e) => e.isNotEmpty).lastOrNull ?? p;
String fmtSize(int b) {
  if (b < 1024) return '$b B';
  const u = ['KB', 'MB', 'GB', 'TB'];
  var v = b / 1024;
  var i = 0;
  while (v >= 1024 && i < u.length - 1) {
    v /= 1024;
    i++;
  }
  return '${v.toStringAsFixed(v >= 100 ? 0 : 1)} ${u[i]}';
}

String fmtDate(DateTime d) =>
    '${d.year}/${d.month.toString().padLeft(2, '0')}/${d.day.toString().padLeft(2, '0')} ${d.hour.toString().padLeft(2, '0')}:${d.minute.toString().padLeft(2, '0')}';
String fmtDur(Duration d) {
  final h = d.inHours, m = d.inMinutes % 60, s = d.inSeconds % 60;
  return h > 0
      ? '$h:${m.toString().padLeft(2, '0')}:${s.toString().padLeft(2, '0')}'
      : '$m:${s.toString().padLeft(2, '0')}';
}

IconData iconFor(String p, bool isDir) {
  if (isDir) return Icons.folder_rounded;
  final e = extOf(p);
  if (imageExt.contains(e)) return Icons.image_rounded;
  if (videoExt.contains(e)) return Icons.movie_rounded;
  if (audioExt.contains(e)) return Icons.audiotrack_rounded;
  if (e == 'apk') return Icons.android_rounded;
  if (e == 'pdf') return Icons.picture_as_pdf_rounded;
  if ({'zip', 'rar', '7z', 'tar', 'gz'}.contains(e))
    return Icons.archive_rounded;
  if (docExt.contains(e)) return Icons.description_rounded;
  return Icons.insert_drive_file_rounded;
}

Color colorFor(BuildContext c, String p, bool isDir) {
  if (isDir) return const Color(0xFFFFB300);
  final e = extOf(p);
  if (imageExt.contains(e)) return const Color(0xFF26A69A);
  if (videoExt.contains(e)) return const Color(0xFF7E57C2);
  if (audioExt.contains(e)) return const Color(0xFFEF5350);
  if (e == 'apk') return const Color(0xFF66BB6A);
  return Theme.of(c).colorScheme.primary;
}

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final prefs = await SharedPreferences.getInstance();
  runApp(AmaniFilesApp(dark: prefs.getBool('dark') ?? true));
}

class AmaniFilesApp extends StatefulWidget {
  final bool dark;
  const AmaniFilesApp({super.key, required this.dark});
  @override
  State<AmaniFilesApp> createState() => _AmaniFilesAppState();
}

class _AmaniFilesAppState extends State<AmaniFilesApp> {
  late bool dark = widget.dark;
  Future<void> toggleTheme() async {
    setState(() => dark = !dark);
    (await SharedPreferences.getInstance()).setBool('dark', dark);
  }

  @override
  Widget build(BuildContext context) {
    final seed = const Color(0xFF00897B);
    return MaterialApp(
      title: 'ملفات أماني',
      debugShowCheckedModeBanner: false,
      themeMode: dark ? ThemeMode.dark : ThemeMode.light,
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: ColorScheme.fromSeed(seedColor: seed),
      ),
      darkTheme: ThemeData(
        useMaterial3: true,
        colorScheme: ColorScheme.fromSeed(
          seedColor: seed,
          brightness: Brightness.dark,
        ),
      ),
      builder: (c, child) =>
          Directionality(textDirection: TextDirection.rtl, child: child!),
      home: HomePage(dark: dark, onToggleTheme: toggleTheme),
    );
  }
}

enum Category { all, images, videos, audio, docs, downloads, apks }

extension CatX on Category {
  String get label => switch (this) {
    Category.all => 'الملفات',
    Category.images => 'الصور',
    Category.videos => 'الفيديو',
    Category.audio => 'الصوت',
    Category.docs => 'المستندات',
    Category.downloads => 'التحميلات',
    Category.apks => 'APK',
  };
  IconData get icon => switch (this) {
    Category.all => Icons.folder_rounded,
    Category.images => Icons.photo_library_rounded,
    Category.videos => Icons.video_library_rounded,
    Category.audio => Icons.library_music_rounded,
    Category.docs => Icons.description_rounded,
    Category.downloads => Icons.download_rounded,
    Category.apks => Icons.android_rounded,
  };
  bool match(String p) {
    final e = extOf(p);
    return switch (this) {
      Category.all => true,
      Category.images => imageExt.contains(e),
      Category.videos => videoExt.contains(e),
      Category.audio => audioExt.contains(e),
      Category.docs => docExt.contains(e),
      Category.downloads => true,
      Category.apks => e == 'apk',
    };
  }
}

class Entry {
  final FileSystemEntity entity;
  final FileStat stat;
  Entry(this.entity, this.stat);
  bool get isDir => entity is Directory;
  String get path => entity.path;
  String get name => nameOf(path);
}

class HomePage extends StatefulWidget {
  final bool dark;
  final VoidCallback onToggleTheme;
  const HomePage({super.key, required this.dark, required this.onToggleTheme});
  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> {
  bool? granted;
  Category cat = Category.all;
  String dir = rootPath;
  List<Entry> items = [];
  bool loading = false, grid = false, searching = false;
  String query = '', sort = 'name';
  final selected = <String>{};
  List<String> clipboard = [];
  bool cutMode = false;
  int totalBytes = 0, freeBytes = 0;

  @override
  void initState() {
    super.initState();
    _init();
  }

  Future<void> _init() async {
    final ok = await Permission.manageExternalStorage.isGranted;
    if (!mounted) return;
    setState(() => granted = ok);
    if (ok) {
      _load();
      _storage();
    }
  }

  Future<void> _request() async {
    var s = await Permission.manageExternalStorage.request();
    if (!s.isGranted) {
      await [
        Permission.storage,
        Permission.photos,
        Permission.videos,
        Permission.audio,
      ].request();
      s = await Permission.manageExternalStorage.status;
    }
    if (!mounted) return;
    setState(() => granted = s.isGranted);
    if (s.isGranted) {
      _load();
      _storage();
    } else
      _snack('بلا صلاحية ما نقدرش نوصل للملفات كاملة');
  }

  Future<void> _storage() async {
    try {
      final r = await const MethodChannel('amani/storage')
          .invokeMapMethod<String, int>('usage');
      if (r != null && mounted) {
        setState(() {
          totalBytes = r['total'] ?? 0;
          freeBytes = r['free'] ?? 0;
        });
      }
    } catch (_) {}
  }

  void _snack(String m) {
    if (mounted)
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(m)));
  }

  Future<void> _load() async {
    setState(() {
      loading = true;
      selected.clear();
    });
    final out = <Entry>[];
    try {
      if (cat == Category.all) {
        await for (final e in Directory(dir).list(followLinks: false)) {
          if (nameOf(e.path).startsWith('.')) continue;
          out.add(Entry(e, await e.stat()));
        }
      } else {
        final base = cat == Category.downloads
            ? '$rootPath/Download'
            : rootPath;
        var count = 0;
        await for (final e in Directory(
          base,
        ).list(recursive: true, followLinks: false).handleError((_) {})) {
          if (e is! File) continue;
          if (e.path.contains('/Android/data/') ||
              e.path.contains('/Android/obb/'))
            continue;
          if (!cat.match(e.path)) continue;
          out.add(Entry(e, await e.stat()));
          if (++count >= 3000) break;
        }
      }
    } catch (e) {
      _snack('ما قدرتش نقرا: $e');
    }
    _sort(out);
    if (mounted)
      setState(() {
        items = out;
        loading = false;
      });
  }

  void _sort(List<Entry> l) {
    l.sort((a, b) {
      if (a.isDir != b.isDir) return a.isDir ? -1 : 1;
      return switch (sort) {
        'size' => b.stat.size.compareTo(a.stat.size),
        'date' => b.stat.modified.compareTo(a.stat.modified),
        _ => a.name.toLowerCase().compareTo(b.name.toLowerCase()),
      };
    });
  }

  List<Entry> get visible => query.isEmpty
      ? items
      : items
            .where((e) => e.name.toLowerCase().contains(query.toLowerCase()))
            .toList();

  void _open(Entry e) {
    if (selected.isNotEmpty) {
      _toggle(e);
      return;
    }
    if (e.isDir) {
      setState(() {
        dir = e.path;
        cat = Category.all;
      });
      _load();
      return;
    }
    final ext = extOf(e.path);
    if (imageExt.contains(ext)) {
      final imgs = visible
          .where((x) => imageExt.contains(extOf(x.path)))
          .toList();
      Navigator.push(
        context,
        MaterialPageRoute(
          builder: (_) => ImageViewer(
            files: imgs.map((x) => x.path).toList(),
            index: imgs.indexWhere((x) => x.path == e.path),
            onChanged: _load,
          ),
        ),
      );
    } else if (videoExt.contains(ext)) {
      Navigator.push(
        context,
        MaterialPageRoute(builder: (_) => VideoPage(path: e.path)),
      );
    } else if (audioExt.contains(ext)) {
      Navigator.push(
        context,
        MaterialPageRoute(builder: (_) => AudioPage(path: e.path)),
      );
    } else {
      OpenFilex.open(e.path);
    }
  }

  void _toggle(Entry e) => setState(
    () => selected.contains(e.path)
        ? selected.remove(e.path)
        : selected.add(e.path),
  );

  Future<bool> _confirm(String title, String body) async =>
      await showDialog<bool>(
        context: context,
        builder: (c) => AlertDialog(
          title: Text(title),
          content: Text(body),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(c, false),
              child: const Text('إلغاء'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(c, true),
              child: const Text('تأكيد'),
            ),
          ],
        ),
      ) ??
      false;

  Future<void> _delete(List<String> paths) async {
    if (!await _confirm(
      'حذف نهائي؟',
      'غادي يتحذفو ${paths.length} عنصر وما كاينش تراجع.',
    ))
      return;
    var ok = 0;
    for (final p in paths) {
      try {
        final t = await FileSystemEntity.type(p);
        if (t == FileSystemEntityType.directory) {
          await Directory(p).delete(recursive: true);
        } else {
          await File(p).delete();
        }
        ok++;
      } catch (_) {}
    }
    _snack('تحذفو $ok من ${paths.length}');
    _load();
  }

  Future<void> _rename(Entry e) async {
    final ctrl = TextEditingController(text: e.name);
    final name = await showDialog<String>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('إعادة التسمية'),
        content: TextField(controller: ctrl, autofocus: true),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(c),
            child: const Text('إلغاء'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(c, ctrl.text.trim()),
            child: const Text('حفظ'),
          ),
        ],
      ),
    );
    if (name == null || name.isEmpty || name == e.name || name.contains('/'))
      return;
    try {
      final dest = '${File(e.path).parent.path}/$name';
      if (await FileSystemEntity.type(dest) != FileSystemEntityType.notFound) {
        _snack('كاين ملف بنفس الاسم');
        return;
      }
      await e.entity.rename(dest);
      _load();
    } catch (err) {
      _snack('فشلت إعادة التسمية: $err');
    }
  }

  Future<void> _newFolder() async {
    final ctrl = TextEditingController();
    final name = await showDialog<String>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('مجلد جديد'),
        content: TextField(
          controller: ctrl,
          autofocus: true,
          decoration: const InputDecoration(hintText: 'اسم المجلد'),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(c),
            child: const Text('إلغاء'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(c, ctrl.text.trim()),
            child: const Text('إنشاء'),
          ),
        ],
      ),
    );
    if (name == null || name.isEmpty || name.contains('/')) return;
    try {
      await Directory('$dir/$name').create();
      _load();
    } catch (e) {
      _snack('ما تصاوبش المجلد: $e');
    }
  }

  Future<void> _copyEntity(String src, String dest) async {
    final t = await FileSystemEntity.type(src);
    if (t == FileSystemEntityType.directory) {
      await Directory(dest).create(recursive: true);
      await for (final e in Directory(src).list()) {
        await _copyEntity(e.path, '$dest/${nameOf(e.path)}');
      }
    } else {
      await File(src).copy(dest);
    }
  }

  Future<void> _paste() async {
    if (clipboard.isEmpty) return;
    final conflicts = <String>[];
    for (final p in clipboard) {
      if (await FileSystemEntity.type('$dir/${nameOf(p)}') !=
          FileSystemEntityType.notFound) {
        conflicts.add(nameOf(p));
      }
    }
    if (conflicts.isNotEmpty &&
        !await _confirm(
          'تعويض الملفات؟',
          'هادو كاينين أصلاً وغادي يتعوضو:\n${conflicts.join('\n')}',
        ))
      return;
    var ok = 0;
    for (final p in clipboard) {
      final dest = '$dir/${nameOf(p)}';
      if (p == dest) continue;
      try {
        if (cutMode) {
          try {
            await FileSystemEntity.type(p) == FileSystemEntityType.directory
                ? await Directory(p).rename(dest)
                : await File(p).rename(dest);
          } catch (_) {
            await _copyEntity(p, dest);
            await File(p).delete();
          }
        } else {
          await _copyEntity(p, dest);
        }
        ok++;
      } catch (_) {}
    }
    _snack('تسالات العملية: $ok من ${clipboard.length}');
    setState(() {
      clipboard = [];
    });
    _load();
  }

  void _properties(Entry e) {
    showModalBottomSheet(
      context: context,
      builder: (c) => Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(e.name, style: Theme.of(c).textTheme.titleMedium),
            const SizedBox(height: 12),
            Text('المسار: ${e.path}'),
            Text('النوع: ${e.isDir ? 'مجلد' : extOf(e.path).toUpperCase()}'),
            if (!e.isDir) Text('الحجم: ${fmtSize(e.stat.size)}'),
            Text('آخر تعديل: ${fmtDate(e.stat.modified)}'),
          ],
        ),
      ),
    );
  }

  Future<void> _share(List<String> paths) async {
    final files = paths
        .where((p) => File(p).existsSync())
        .map((p) => XFile(p))
        .toList();
    if (files.isEmpty) {
      _snack('المجلدات ما كتتشاركش مباشرة');
      return;
    }
    await SharePlus.instance.share(ShareParams(files: files));
  }

  void _menu(Entry e) {
    showModalBottomSheet(
      context: context,
      builder: (c) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            ListTile(
              leading: const Icon(Icons.open_in_new),
              title: const Text('فتح'),
              onTap: () {
                Navigator.pop(c);
                _open(e);
              },
            ),
            if (!e.isDir)
              ListTile(
                leading: const Icon(Icons.apps),
                title: const Text('فتح بتطبيق آخر'),
                onTap: () {
                  Navigator.pop(c);
                  OpenFilex.open(e.path);
                },
              ),
            ListTile(
              leading: const Icon(Icons.share),
              title: const Text('مشاركة'),
              onTap: () {
                Navigator.pop(c);
                _share([e.path]);
              },
            ),
            ListTile(
              leading: const Icon(Icons.copy),
              title: const Text('نسخ'),
              onTap: () {
                Navigator.pop(c);
                setState(() {
                  clipboard = [e.path];
                  cutMode = false;
                });
                _snack('تنسخ، روح للمجلد ولصق');
              },
            ),
            ListTile(
              leading: const Icon(Icons.content_cut),
              title: const Text('نقل'),
              onTap: () {
                Navigator.pop(c);
                setState(() {
                  clipboard = [e.path];
                  cutMode = true;
                });
                _snack('روح للمجلد المقصود ولصق');
              },
            ),
            ListTile(
              leading: const Icon(Icons.drive_file_rename_outline),
              title: const Text('إعادة التسمية'),
              onTap: () {
                Navigator.pop(c);
                _rename(e);
              },
            ),
            ListTile(
              leading: const Icon(Icons.info_outline),
              title: const Text('الخصائص'),
              onTap: () {
                Navigator.pop(c);
                _properties(e);
              },
            ),
            ListTile(
              leading: const Icon(Icons.delete, color: Colors.red),
              title: const Text('حذف', style: TextStyle(color: Colors.red)),
              onTap: () {
                Navigator.pop(c);
                _delete([e.path]);
              },
            ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (granted == null) {
      return const Scaffold(body: Center(child: CircularProgressIndicator()));
    }
    if (!granted!) {
      return Scaffold(
        body: Padding(
          padding: const EdgeInsets.all(28),
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(
                Icons.folder_open_rounded,
                size: 88,
                color: Theme.of(context).colorScheme.primary,
              ),
              const SizedBox(height: 20),
              Text(
                'ملفات أماني',
                style: Theme.of(context).textTheme.headlineMedium,
              ),
              const SizedBox(height: 12),
              const Text(
                'باش نتحكم في ملفات هاتفك كاملة — تصفح، نقل، حذف، فيديو وصور — خاصني صلاحية الوصول لكل الملفات. غادي تفتح ليك صفحة الإعدادات، فعّلها ورجع.',
                textAlign: TextAlign.center,
              ),
              const SizedBox(height: 24),
              FilledButton.icon(
                onPressed: _request,
                icon: const Icon(Icons.lock_open),
                label: const Text('عطيني الصلاحية'),
              ),
            ],
          ),
        ),
      );
    }
    final used = totalBytes - freeBytes;
    return PopScope(
      canPop: cat != Category.all ? false : dir == rootPath && selected.isEmpty,
      onPopInvokedWithResult: (did, _) {
        if (did) return;
        if (selected.isNotEmpty) {
          setState(selected.clear);
        } else if (cat != Category.all) {
          setState(() => cat = Category.all);
          _load();
        } else if (dir != rootPath) {
          setState(() => dir = Directory(dir).parent.path);
          _load();
        }
      },
      child: Scaffold(
        appBar: AppBar(
          title: searching
              ? TextField(
                  autofocus: true,
                  decoration: const InputDecoration(
                    hintText: 'قلب على ملف…',
                    border: InputBorder.none,
                  ),
                  onChanged: (v) => setState(() => query = v),
                )
              : Text(
                  selected.isEmpty ? 'ملفات أماني' : '${selected.length} مختار',
                ),
          actions: [
            IconButton(
              icon: Icon(searching ? Icons.close : Icons.search),
              onPressed: () => setState(() {
                searching = !searching;
                query = '';
              }),
            ),
            IconButton(
              icon: Icon(grid ? Icons.view_list : Icons.grid_view),
              onPressed: () => setState(() => grid = !grid),
            ),
            PopupMenuButton<String>(
              onSelected: (v) {
                if (v == 'theme')
                  widget.onToggleTheme();
                else if (v == 'folder')
                  _newFolder();
                else {
                  setState(() => sort = v);
                  _sort(items);
                }
              },
              itemBuilder: (_) => [
                const PopupMenuItem(value: 'name', child: Text('ترتيب بالاسم')),
                const PopupMenuItem(
                  value: 'date',
                  child: Text('ترتيب بالتاريخ'),
                ),
                const PopupMenuItem(value: 'size', child: Text('ترتيب بالحجم')),
                const PopupMenuItem(value: 'folder', child: Text('مجلد جديد')),
                PopupMenuItem(
                  value: 'theme',
                  child: Text(widget.dark ? 'الوضع الفاتح' : 'الوضع الداكن'),
                ),
              ],
            ),
          ],
        ),
        body: Column(
          children: [
            SizedBox(
              height: 52,
              child: ListView(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.symmetric(
                  horizontal: 12,
                  vertical: 8,
                ),
                children: Category.values
                    .map(
                      (c) => Padding(
                        padding: const EdgeInsetsDirectional.only(end: 8),
                        child: ChoiceChip(
                          avatar: Icon(c.icon, size: 18),
                          label: Text(c.label),
                          selected: cat == c,
                          onSelected: (_) {
                            setState(() {
                              cat = c;
                              if (c == Category.all) dir = rootPath;
                            });
                            _load();
                          },
                        ),
                      ),
                    )
                    .toList(),
              ),
            ),
            if (totalBytes > 0)
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 16),
                child: Column(
                  children: [
                    LinearProgressIndicator(
                      value: used / totalBytes,
                      minHeight: 6,
                      borderRadius: BorderRadius.circular(3),
                    ),
                    const SizedBox(height: 4),
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Text(
                          'المستعمل ${fmtSize(used)}',
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                        Text(
                          'الخاوي ${fmtSize(freeBytes)} من ${fmtSize(totalBytes)}',
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            if (cat == Category.all)
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
                child: Align(
                  alignment: AlignmentDirectional.centerStart,
                  child: Text(
                    dir.replaceFirst(rootPath, 'الذاكرة الداخلية'),
                    style: Theme.of(context).textTheme.bodySmall,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
              ),
            Expanded(
              child: loading
                  ? const Center(child: CircularProgressIndicator())
                  : visible.isEmpty
                  ? const Center(child: Text('ما كاين والو هنا'))
                  : RefreshIndicator(
                      onRefresh: _load,
                      child: grid ? _grid() : _list(),
                    ),
            ),
          ],
        ),
        bottomNavigationBar: selected.isNotEmpty || clipboard.isNotEmpty
            ? SafeArea(
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                  children: [
                    if (clipboard.isNotEmpty) ...[
                      TextButton.icon(
                        onPressed: _paste,
                        icon: const Icon(Icons.paste),
                        label: Text('لصق (${clipboard.length})'),
                      ),
                      TextButton(
                        onPressed: () => setState(() => clipboard = []),
                        child: const Text('إلغاء'),
                      ),
                    ],
                    if (selected.isNotEmpty) ...[
                      IconButton(
                        icon: const Icon(Icons.copy),
                        tooltip: 'نسخ',
                        onPressed: () => setState(() {
                          clipboard = selected.toList();
                          cutMode = false;
                          selected.clear();
                        }),
                      ),
                      IconButton(
                        icon: const Icon(Icons.content_cut),
                        tooltip: 'نقل',
                        onPressed: () => setState(() {
                          clipboard = selected.toList();
                          cutMode = true;
                          selected.clear();
                        }),
                      ),
                      IconButton(
                        icon: const Icon(Icons.share),
                        tooltip: 'مشاركة',
                        onPressed: () => _share(selected.toList()),
                      ),
                      IconButton(
                        icon: const Icon(Icons.delete, color: Colors.red),
                        tooltip: 'حذف',
                        onPressed: () => _delete(selected.toList()),
                      ),
                    ],
                  ],
                ),
              )
            : null,
        floatingActionButton: cat == Category.all && selected.isEmpty
            ? FloatingActionButton(
                onPressed: _newFolder,
                tooltip: 'مجلد جديد',
                child: const Icon(Icons.create_new_folder_rounded),
              )
            : null,
      ),
    );
  }

  Widget _thumb(Entry e, double size) {
    if (!e.isDir && imageExt.contains(extOf(e.path))) {
      return ClipRRect(
        borderRadius: BorderRadius.circular(10),
        child: Image.file(
          File(e.path),
          width: size,
          height: size,
          fit: BoxFit.cover,
          cacheWidth: 240,
          errorBuilder: (_, _, _) => Icon(
            iconFor(e.path, false),
            size: size * .7,
            color: colorFor(context, e.path, false),
          ),
        ),
      );
    }
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(
        color: colorFor(context, e.path, e.isDir).withValues(alpha: .15),
        borderRadius: BorderRadius.circular(10),
      ),
      child: Icon(
        iconFor(e.path, e.isDir),
        size: size * .62,
        color: colorFor(context, e.path, e.isDir),
      ),
    );
  }

  Widget _list() => ListView.builder(
    itemCount: visible.length,
    itemBuilder: (c, i) {
      final e = visible[i];
      final sel = selected.contains(e.path);
      return ListTile(
        selected: sel,
        leading: Stack(
          children: [
            _thumb(e, 48),
            if (sel)
              const PositionedDirectional(
                end: 0,
                bottom: 0,
                child: CircleAvatar(
                  radius: 10,
                  child: Icon(Icons.check, size: 14),
                ),
              ),
          ],
        ),
        title: Text(e.name, maxLines: 1, overflow: TextOverflow.ellipsis),
        subtitle: Text(
          e.isDir
              ? fmtDate(e.stat.modified)
              : '${fmtSize(e.stat.size)} • ${fmtDate(e.stat.modified)}',
        ),
        trailing: IconButton(
          icon: const Icon(Icons.more_vert),
          onPressed: () => _menu(e),
        ),
        onTap: () => _open(e),
        onLongPress: () => _toggle(e),
      );
    },
  );
  Widget _grid() => GridView.builder(
    padding: const EdgeInsets.all(12),
    gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
      crossAxisCount: 3,
      mainAxisSpacing: 12,
      crossAxisSpacing: 12,
      childAspectRatio: .78,
    ),
    itemCount: visible.length,
    itemBuilder: (c, i) {
      final e = visible[i];
      final sel = selected.contains(e.path);
      return InkWell(
        onTap: () => _open(e),
        onLongPress: () => _toggle(e),
        child: Column(
          children: [
            Expanded(
              child: Stack(
                fit: StackFit.expand,
                children: [
                  _thumb(e, 200),
                  if (sel)
                    const PositionedDirectional(
                      end: 4,
                      top: 4,
                      child: CircleAvatar(
                        radius: 12,
                        child: Icon(Icons.check, size: 16),
                      ),
                    ),
                ],
              ),
            ),
            const SizedBox(height: 6),
            Text(
              e.name,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              textAlign: TextAlign.center,
            ),
            if (!e.isDir)
              Text(
                fmtSize(e.stat.size),
                style: Theme.of(c).textTheme.bodySmall,
              ),
          ],
        ),
      );
    },
  );
}

// ---------- Image viewer ----------
class ImageViewer extends StatefulWidget {
  final List<String> files;
  final int index;
  final VoidCallback onChanged;
  const ImageViewer({
    super.key,
    required this.files,
    required this.index,
    required this.onChanged,
  });
  @override
  State<ImageViewer> createState() => _ImageViewerState();
}

class _ImageViewerState extends State<ImageViewer> {
  late final PageController pc = PageController(
    initialPage: max(0, widget.index),
  );
  late int cur = max(0, widget.index);
  @override
  Widget build(BuildContext context) {
    final path = widget.files[cur];
    return Scaffold(
      backgroundColor: Colors.black,
      appBar: AppBar(
        backgroundColor: Colors.black,
        foregroundColor: Colors.white,
        title: Text(
          '${nameOf(path)}  (${cur + 1}/${widget.files.length})',
          style: const TextStyle(fontSize: 15),
        ),
        actions: [
          IconButton(
            icon: const Icon(Icons.share),
            onPressed: () =>
                SharePlus.instance.share(ShareParams(files: [XFile(path)])),
          ),
          IconButton(
            icon: const Icon(Icons.info_outline),
            onPressed: () async {
              final st = await File(path).stat();
              if (!context.mounted) return;
              showDialog(
                context: context,
                builder: (c) => AlertDialog(
                  title: Text(nameOf(path)),
                  content: Text(
                    'المسار: $path\nالحجم: ${fmtSize(st.size)}\nالتاريخ: ${fmtDate(st.modified)}',
                  ),
                  actions: [
                    TextButton(
                      onPressed: () => Navigator.pop(c),
                      child: const Text('صافي'),
                    ),
                  ],
                ),
              );
            },
          ),
          IconButton(
            icon: const Icon(Icons.delete),
            onPressed: () async {
              final ok = await showDialog<bool>(
                context: context,
                builder: (c) => AlertDialog(
                  title: const Text('حذف الصورة؟'),
                  actions: [
                    TextButton(
                      onPressed: () => Navigator.pop(c, false),
                      child: const Text('إلغاء'),
                    ),
                    FilledButton(
                      onPressed: () => Navigator.pop(c, true),
                      child: const Text('حذف'),
                    ),
                  ],
                ),
              );
              if (ok == true) {
                await File(path).delete();
                widget.onChanged();
                if (context.mounted) Navigator.pop(context);
              }
            },
          ),
        ],
      ),
      body: PageView.builder(
        controller: pc,
        itemCount: widget.files.length,
        onPageChanged: (i) => setState(() => cur = i),
        itemBuilder: (_, i) => InteractiveViewer(
          minScale: .5,
          maxScale: 6,
          child: Center(
            child: Image.file(File(widget.files[i]), fit: BoxFit.contain),
          ),
        ),
      ),
    );
  }
}

// ---------- Video player ----------
class Sub {
  final Duration start, end;
  final String text;
  Sub(this.start, this.end, this.text);
}

List<Sub> parseSrt(String content) {
  final out = <Sub>[];
  final re = RegExp(
    r'(\d+):(\d+):(\d+)[,.](\d+)\s*-->\s*(\d+):(\d+):(\d+)[,.](\d+)',
  );
  for (final block in content.split(RegExp(r'\n\s*\n'))) {
    final m = re.firstMatch(block);
    if (m == null) continue;
    Duration d(int a, int b, int c, int ms) =>
        Duration(hours: a, minutes: b, seconds: c, milliseconds: ms);
    final lines = block
        .split('\n')
        .skipWhile((l) => !l.contains('-->'))
        .skip(1)
        .map((l) => l.replaceAll(RegExp(r'<[^>]*>'), '').trim())
        .where((l) => l.isNotEmpty)
        .join('\n');
    if (lines.isNotEmpty) {
      out.add(
        Sub(
          d(
            int.parse(m[1]!),
            int.parse(m[2]!),
            int.parse(m[3]!),
            int.parse(m[4]!),
          ),
          d(
            int.parse(m[5]!),
            int.parse(m[6]!),
            int.parse(m[7]!),
            int.parse(m[8]!),
          ),
          lines,
        ),
      );
    }
  }
  return out;
}

class VideoPage extends StatefulWidget {
  final String path;
  const VideoPage({super.key, required this.path});
  @override
  State<VideoPage> createState() => _VideoPageState();
}

class _VideoPageState extends State<VideoPage> {
  late final VideoPlayerController ctrl;
  List<Sub> subs = [];
  bool showControls = true, subsOn = true;
  Timer? hideTimer;
  double brightness = .5, volume = .5;
  String? gestureLabel;

  @override
  void initState() {
    super.initState();
    ctrl = VideoPlayerController.file(File(widget.path))
      ..initialize().then((_) {
        if (mounted) {
          setState(() {});
          ctrl.play();
          _armHide();
        }
      });
    ctrl.addListener(() {
      if (mounted) setState(() {});
    });
    _loadSubs();
    ScreenBrightness().application
        .then((v) => brightness = v)
        .catchError((_) => brightness);
    VolumeController.instance.getVolume().then((v) => volume = v);
  }

  Future<void> _loadSubs() async {
    final base = widget.path.substring(
      0,
      widget.path.length - extOf(widget.path).length - 1,
    );
    for (final cand in ['$base.srt', '$base.ar.srt', '$base.en.srt']) {
      final f = File(cand);
      if (await f.exists()) {
        subs = parseSrt(await f.readAsString());
        if (mounted) setState(() {});
        return;
      }
    }
  }

  void _armHide() {
    hideTimer?.cancel();
    hideTimer = Timer(const Duration(seconds: 3), () {
      if (mounted && ctrl.value.isPlaying) setState(() => showControls = false);
    });
  }

  @override
  void dispose() {
    hideTimer?.cancel();
    ctrl.dispose();
    SystemChrome.setPreferredOrientations(DeviceOrientation.values);
    ScreenBrightness().resetApplicationScreenBrightness().catchError((_) {});
    super.dispose();
  }

  String get currentSub {
    if (!subsOn) return '';
    final p = ctrl.value.position;
    for (final s in subs) {
      if (p >= s.start && p <= s.end) return s.text;
    }
    return '';
  }

  @override
  Widget build(BuildContext context) {
    final v = ctrl.value;
    return Scaffold(
      backgroundColor: Colors.black,
      body: SafeArea(
        child: Stack(
          children: [
            Center(
              child: v.isInitialized
                  ? AspectRatio(
                      aspectRatio: v.aspectRatio,
                      child: VideoPlayer(ctrl),
                    )
                  : const CircularProgressIndicator(color: Colors.white),
            ),
            Positioned.fill(
              child: Row(
                children: [
                  Expanded(
                    child: GestureDetector(
                      onTap: () => setState(() {
                        showControls = !showControls;
                        _armHide();
                      }),
                      onDoubleTap: () =>
                          ctrl.seekTo(v.position - const Duration(seconds: 10)),
                      onVerticalDragUpdate: (d) {
                        brightness = (brightness - d.delta.dy / 300).clamp(
                          0.0,
                          1.0,
                        );
                        ScreenBrightness()
                            .setApplicationScreenBrightness(brightness)
                            .catchError((_) {});
                        setState(
                          () => gestureLabel =
                              'الإضاءة ${(brightness * 100).round()}%',
                        );
                      },
                      onVerticalDragEnd: (_) =>
                          setState(() => gestureLabel = null),
                    ),
                  ),
                  Expanded(
                    child: GestureDetector(
                      onTap: () => setState(() {
                        showControls = !showControls;
                        _armHide();
                      }),
                      onDoubleTap: () =>
                          ctrl.seekTo(v.position + const Duration(seconds: 10)),
                      onVerticalDragUpdate: (d) {
                        volume = (volume - d.delta.dy / 300).clamp(0.0, 1.0);
                        VolumeController.instance.setVolume(volume);
                        setState(
                          () =>
                              gestureLabel = 'الصوت ${(volume * 100).round()}%',
                        );
                      },
                      onVerticalDragEnd: (_) =>
                          setState(() => gestureLabel = null),
                    ),
                  ),
                ],
              ),
            ),
            if (gestureLabel != null)
              Center(
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 16,
                    vertical: 8,
                  ),
                  decoration: BoxDecoration(
                    color: Colors.black54,
                    borderRadius: BorderRadius.circular(20),
                  ),
                  child: Text(
                    gestureLabel!,
                    style: const TextStyle(color: Colors.white),
                  ),
                ),
              ),
            if (currentSub.isNotEmpty)
              Positioned(
                left: 16,
                right: 16,
                bottom: 84,
                child: Text(
                  currentSub,
                  textAlign: TextAlign.center,
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 18,
                    shadows: [Shadow(color: Colors.black, blurRadius: 6)],
                  ),
                ),
              ),
            if (showControls) ...[
              Positioned(
                top: 0,
                left: 0,
                right: 0,
                child: Row(
                  children: [
                    IconButton(
                      icon: const Icon(Icons.arrow_back, color: Colors.white),
                      onPressed: () => Navigator.pop(context),
                    ),
                    Expanded(
                      child: Text(
                        nameOf(widget.path),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(color: Colors.white),
                      ),
                    ),
                    if (subs.isNotEmpty)
                      IconButton(
                        icon: Icon(
                          subsOn ? Icons.subtitles : Icons.subtitles_off,
                          color: Colors.white,
                        ),
                        onPressed: () => setState(() => subsOn = !subsOn),
                      ),
                    PopupMenuButton<double>(
                      icon: const Icon(Icons.speed, color: Colors.white),
                      onSelected: (s) => ctrl.setPlaybackSpeed(s),
                      itemBuilder: (_) => [.5, .75, 1.0, 1.25, 1.5, 2.0]
                          .map(
                            (s) =>
                                PopupMenuItem(value: s, child: Text('${s}x')),
                          )
                          .toList(),
                    ),
                  ],
                ),
              ),
              Positioned(
                bottom: 0,
                left: 0,
                right: 0,
                child: Column(
                  children: [
                    Slider(
                      value: v.duration.inMilliseconds == 0
                          ? 0
                          : v.position.inMilliseconds /
                                v.duration.inMilliseconds,
                      onChanged: (x) => ctrl.seekTo(v.duration * x),
                    ),
                    Row(
                      children: [
                        IconButton(
                          icon: Icon(
                            v.isPlaying ? Icons.pause : Icons.play_arrow,
                            color: Colors.white,
                            size: 32,
                          ),
                          onPressed: () {
                            v.isPlaying ? ctrl.pause() : ctrl.play();
                            _armHide();
                          },
                        ),
                        Text(
                          '${fmtDur(v.position)} / ${fmtDur(v.duration)}',
                          style: const TextStyle(color: Colors.white),
                        ),
                        const Spacer(),
                        IconButton(
                          icon: const Icon(
                            Icons.fullscreen,
                            color: Colors.white,
                          ),
                          onPressed: () {
                            final land =
                                MediaQuery.orientationOf(context) ==
                                Orientation.portrait;
                            SystemChrome.setPreferredOrientations(
                              land
                                  ? [
                                      DeviceOrientation.landscapeLeft,
                                      DeviceOrientation.landscapeRight,
                                    ]
                                  : [DeviceOrientation.portraitUp],
                            );
                          },
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}

// ---------- Audio player ----------
class AudioPage extends StatefulWidget {
  final String path;
  const AudioPage({super.key, required this.path});
  @override
  State<AudioPage> createState() => _AudioPageState();
}

class _AudioPageState extends State<AudioPage> {
  final player = AudioPlayer();
  @override
  void initState() {
    super.initState();
    player.setFilePath(widget.path).then((_) => player.play());
  }

  @override
  void dispose() {
    player.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: Text(nameOf(widget.path))),
      body: Padding(
        padding: const EdgeInsets.all(28),
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Icon(
              Icons.audiotrack_rounded,
              size: 110,
              color: Theme.of(context).colorScheme.primary,
            ),
            const SizedBox(height: 16),
            Text(
              nameOf(widget.path),
              textAlign: TextAlign.center,
              style: Theme.of(context).textTheme.titleMedium,
            ),
            const SizedBox(height: 28),
            StreamBuilder<Duration>(
              stream: player.positionStream,
              builder: (c, snap) {
                final pos = snap.data ?? Duration.zero;
                final dur = player.duration ?? Duration.zero;
                return Column(
                  children: [
                    Slider(
                      value: dur.inMilliseconds == 0
                          ? 0
                          : (pos.inMilliseconds / dur.inMilliseconds).clamp(
                              0.0,
                              1.0,
                            ),
                      onChanged: (x) => player.seek(dur * x),
                    ),
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [Text(fmtDur(pos)), Text(fmtDur(dur))],
                    ),
                  ],
                );
              },
            ),
            const SizedBox(height: 12),
            StreamBuilder<PlayerState>(
              stream: player.playerStateStream,
              builder: (c, snap) {
                final playing = snap.data?.playing ?? false;
                return Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    IconButton(
                      iconSize: 36,
                      icon: const Icon(Icons.replay_10),
                      onPressed: () => player.seek(
                        player.position - const Duration(seconds: 10),
                      ),
                    ),
                    FilledButton(
                      onPressed: () => playing ? player.pause() : player.play(),
                      child: Icon(
                        playing ? Icons.pause : Icons.play_arrow,
                        size: 32,
                      ),
                    ),
                    IconButton(
                      iconSize: 36,
                      icon: const Icon(Icons.forward_10),
                      onPressed: () => player.seek(
                        player.position + const Duration(seconds: 10),
                      ),
                    ),
                  ],
                );
              },
            ),
          ],
        ),
      ),
    );
  }
}
