import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:swiper_protocol/swiper_protocol.dart';

import '../../app/app_dependencies.dart';
import '../../platform/controller_platform.dart';
import '../update/update_service.dart';

class ControllerHomePage extends StatefulWidget {
  const ControllerHomePage({
    required this.logLevel,
    required this.themeMode,
    required this.onToggleTheme,
    this.platform,
    this.updateChecker,
    super.key,
  });

  final AppLogLevel logLevel;
  final ThemeMode themeMode;
  final VoidCallback onToggleTheme;
  final ControllerPlatform? platform;
  final UpdateChecker? updateChecker;

  @override
  State<ControllerHomePage> createState() => _ControllerHomePageState();
}

class _ControllerHomePageState extends State<ControllerHomePage> {
  static const _maxImageCount = 50;
  static const _maxImageBytes = 30 * 1024 * 1024;

  final _images = <_SelectedImage>[];
  late final TextEditingController _taskNameController;
  late final ControllerPlatform _platform;
  var _tvs = <_DiscoveredTv>[];
  _DiscoveredTv? _selectedTv;
  bool _loopPlayback = true;
  int _uniformDurationSeconds = 10;
  String _transitionType = 'FADE';
  bool _discovering = false;
  bool _addingManual = false;
  bool _publishing = false;
  bool _updating = false;
  String _status = '请先发现 TV，然后选择要播放的图片。';

  @override
  void initState() {
    super.initState();
    _taskNameController = TextEditingController(
      text: _defaultTaskName(DateTime.now()),
    );
    _platform = widget.platform ?? ControllerPlatform.forCurrentPlatform();
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      await _recoverLostImages();
      if (mounted) await _discoverTvs();
    });
  }

  @override
  void dispose() {
    _taskNameController.dispose();
    super.dispose();
  }

  Future<void> _discoverTvs() async {
    if (_discovering) return;
    setState(() {
      _discovering = true;
      _status = '正在搜索同一局域网内的 TV…';
    });
    try {
      final raw = await _platform.discoverTvs();
      final tvs = raw
          .whereType<Map<dynamic, dynamic>>()
          .map(_DiscoveredTv.fromPlatform)
          .where((tv) => tv.fingerprint.length == 64)
          .toList();
      if (!mounted) return;
      setState(() {
        _tvs = tvs;
        _selectedTv = tvs.isEmpty ? null : tvs.first;
        _status = tvs.isEmpty
            ? '没有发现 TV，请确认 TV 端正在运行且连接同一 Wi-Fi。'
            : '已发现 ${tvs.length} 台 TV。';
      });
    } on PlatformException catch (error) {
      if (!mounted) return;
      setState(() => _status = '发现失败：${error.message ?? error.code}');
    } on MissingPluginException {
      if (!mounted) return;
      setState(() => _status = '当前平台尚未提供 TV 发现能力。');
    } catch (error) {
      if (!mounted) return;
      setState(() => _status = '发现失败：$error');
    } finally {
      if (mounted) setState(() => _discovering = false);
    }
  }

  Future<void> _pickImages() async {
    final remaining = _maxImageCount - _images.length;
    if (remaining <= 0) {
      setState(() => _status = '每个播放任务最多选择 $_maxImageCount 张图片。');
      return;
    }
    try {
      final raw = await _platform.pickImages(limit: remaining);
      _addPickedImages(raw);
    } on PlatformException catch (error) {
      if (!mounted) return;
      setState(() => _status = '选择图片失败：${error.message ?? error.code}');
    } on MissingPluginException {
      if (!mounted) return;
      setState(() => _status = '当前平台尚未提供图片选择能力。');
    } catch (error) {
      if (!mounted) return;
      setState(() => _status = '选择图片失败：$error');
    }
  }

  Future<void> _recoverLostImages() async {
    try {
      final raw = await _platform.recoverLostImages();
      _addPickedImages(raw, recovered: true);
    } catch (_) {
      // A failed recovery must not prevent normal discovery and selection.
    }
  }

  void _addPickedImages(List<dynamic> raw, {bool recovered = false}) {
    if (!mounted || raw.isEmpty) return;
    final remaining = _maxImageCount - _images.length;
    final knownPaths = _images.map((image) => image.path).toSet();
    final added = <_SelectedImage>[];
    var oversized = 0;
    var unavailable = 0;
    var duplicates = 0;
    var overLimit = 0;

    for (final value in raw.whereType<Map<dynamic, dynamic>>()) {
      final selected = _SelectedImage.fromPlatform(value);
      final file = File(selected.path);
      if (selected.path.isEmpty || !file.existsSync()) {
        unavailable += 1;
        continue;
      }
      final size = selected.size > 0 ? selected.size : file.lengthSync();
      if (size > _maxImageBytes) {
        oversized += 1;
        continue;
      }
      if (!knownPaths.add(selected.path)) {
        duplicates += 1;
        continue;
      }
      if (added.length >= remaining) {
        overLimit += 1;
        continue;
      }
      added.add(
        _SelectedImage(path: selected.path, name: selected.name, size: size)
          ..durationSeconds = _uniformDurationSeconds,
      );
    }

    if (added.isEmpty &&
        oversized == 0 &&
        unavailable == 0 &&
        duplicates == 0 &&
        overLimit == 0) {
      return;
    }
    final skipped = <String>[
      if (oversized > 0) '$oversized 张超过 30 MiB',
      if (unavailable > 0) '$unavailable 张无法读取',
      if (duplicates > 0) '$duplicates 张重复',
      if (overLimit > 0) '$overLimit 张超过任务上限',
    ];
    setState(() {
      _images.addAll(added);
      final prefix = recovered ? '已恢复' : '已选择';
      _status = added.isEmpty
          ? '没有添加图片：${skipped.join('，')}。'
          : '$prefix ${_images.length}/$_maxImageCount 张图片，可拖动调整播放顺序'
                '${skipped.isEmpty ? '。' : '；已跳过${skipped.join('、')}。'}';
    });
  }

  Future<void> _addTvManually() async {
    final endpoint = await _showManualEndpointDialog();
    if (endpoint == null || _addingManual) return;
    setState(() {
      _addingManual = true;
      _status = '正在连接 ${endpoint.host}:${endpoint.port}…';
    });
    try {
      final device = await const TlsProbeClient(
        connectionTimeout: Duration(seconds: 8),
      ).discoverDevice(host: endpoint.host, port: endpoint.port);
      final tv = _DiscoveredTv(
        deviceId: device.deviceId,
        name: device.name,
        host: device.host,
        port: device.port,
        fingerprint: device.certificateSha256,
      );
      if (!mounted) return;
      setState(() {
        _tvs = [
          tv,
          ..._tvs.where((existing) => existing.deviceId != tv.deviceId),
        ];
        _selectedTv = tv;
        _status = '已连接 ${tv.name}。';
      });
    } catch (error) {
      if (!mounted) return;
      setState(() => _status = '手动连接失败：$error');
    } finally {
      if (mounted) setState(() => _addingManual = false);
    }
  }

  Future<_ManualEndpoint?> _showManualEndpointDialog() async {
    final hostController = TextEditingController();
    final portController = TextEditingController(text: '39821');
    try {
      return await showDialog<_ManualEndpoint>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: const Text('手动添加 TV'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: hostController,
                autofocus: true,
                decoration: const InputDecoration(
                  labelText: 'TV IP 地址或主机名',
                  hintText: '例如 192.168.1.20',
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: portController,
                keyboardType: TextInputType.number,
                decoration: const InputDecoration(labelText: '端口'),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext),
              child: const Text('取消'),
            ),
            FilledButton(
              onPressed: () {
                final host = hostController.text.trim();
                final port = int.tryParse(portController.text.trim());
                if (host.isEmpty || port == null || port < 1 || port > 65535) {
                  return;
                }
                Navigator.pop(dialogContext, _ManualEndpoint(host, port));
              },
              child: const Text('连接'),
            ),
          ],
        ),
      );
    } finally {
      hostController.dispose();
      portController.dispose();
    }
  }

  Future<void> _publish() async {
    final tv = _selectedTv;
    if (tv == null || _images.isEmpty || _publishing) return;
    final taskName = _taskNameController.text.trim();
    if (taskName.isEmpty || taskName.length > 120) {
      setState(() => _status = '请输入 1–120 个字符的任务名称。');
      return;
    }
    setState(() {
      _publishing = true;
      _status = '正在向 ${tv.name} 发送 ${_images.length} 张图片…';
    });
    try {
      final result =
          await const TlsProbeClient(
            connectionTimeout: Duration(seconds: 10),
          ).publishPlaylist(
            host: tv.host,
            port: tv.port,
            certificateSha256: tv.fingerprint,
            items: [
              for (final image in _images)
                TlsPlaylistItem(
                  image: File(image.path),
                  durationMs: image.durationSeconds * 1000,
                  transitionType: _transitionType,
                  transitionDurationMs: _transitionType == 'NONE' ? 0 : 500,
                ),
            ],
            playlistName: taskName,
            loop: _loopPlayback,
          );
      if (!mounted) return;
      setState(() {
        final mode = _loopPlayback ? '循环播放' : '播放一次';
        _status =
            '发布成功：任务“$taskName”已保存，${result.itemCount} 张图片已在 ${tv.name} $mode。';
      });
    } catch (error) {
      if (!mounted) return;
      setState(() => _status = '发布失败：$error');
    } finally {
      if (mounted) setState(() => _publishing = false);
    }
  }

  void _setUniformDuration(int seconds) {
    final duration = seconds.clamp(2, 300);
    setState(() {
      _uniformDurationSeconds = duration;
      for (final image in _images) {
        image.durationSeconds = duration;
      }
    });
  }

  Future<void> _checkForUpdate() async {
    if (_updating) return;
    setState(() {
      _updating = true;
      _status = '正在检查更新…';
    });
    final checker =
        widget.updateChecker ??
        UpdateChecker(
          platform: Platform.isWindows
              ? UpdatePlatform.controllerWindows
              : UpdatePlatform.controllerAndroid,
        );
    try {
      final result = await checker.check();
      if (!mounted) return;
      if (!result.updateAvailable) {
        setState(() {
          _status = '当前已是最新版本（${result.manifest.version}）。';
        });
        return;
      }
      final confirmed = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          title: Text('发现新版本 ${result.manifest.version}'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text('当前版本：${checker.currentVersion}'),
                const SizedBox(height: 8),
                Text('更新包大小：${_formatBytes(result.asset.sizeBytes)}'),
                if (result.manifest.notes.isNotEmpty) ...[
                  const SizedBox(height: 12),
                  Text(result.manifest.notes),
                ],
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext, false),
              child: const Text('稍后'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(dialogContext, true),
              child: const Text('立即更新'),
            ),
          ],
        ),
      );
      if (confirmed != true || !mounted) return;
      setState(() => _status = '正在下载 ${result.manifest.version} 更新包…');
      final directoryPath = await _platform.prepareUpdateDirectory();
      var lastShownPercent = -1;
      final file = await checker.download(
        result.asset,
        Directory(directoryPath),
        onProgress: (received, total) {
          final percent = (received * 100 ~/ total).clamp(0, 100);
          if (percent == lastShownPercent || !mounted) return;
          if (lastShownPercent >= 0 && percent - lastShownPercent < 5) return;
          lastShownPercent = percent;
          setState(() {
            _status = '正在下载 ${result.manifest.version} 更新包… $percent%';
          });
        },
      );
      if (!mounted) return;
      setState(() => _status = '更新包下载并校验完成，正在打开安装程序…');
      final outcome = await _platform.installUpdate(file.path);
      if (!mounted) return;
      switch (outcome) {
        case 'started':
          setState(() => _status = '已打开系统安装程序，请按提示确认更新。');
          break;
        case 'permission_required':
          setState(() {
            _status = '请在系统设置中允许安装未知应用，然后再次点击“检查更新”。';
          });
          break;
        case 'restarting':
          setState(() => _status = '更新已下载，应用即将重启完成更新。');
          await Future<void>.delayed(const Duration(milliseconds: 900));
          if (Platform.isWindows) exit(0);
          break;
        default:
          setState(() => _status = '安装更新失败：$outcome');
          break;
      }
    } on UpdateException catch (error) {
      if (!mounted) return;
      setState(() => _status = '检查更新失败：${error.message}');
    } catch (error) {
      if (!mounted) return;
      setState(() => _status = '检查更新失败：$error');
    } finally {
      checker.close();
      if (mounted) setState(() => _updating = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('TV轮播图'),
        actions: [
          IconButton(
            tooltip: '检查更新',
            onPressed: _updating ? null : _checkForUpdate,
            icon: _updating
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.system_update_outlined),
          ),
          IconButton(
            tooltip: widget.themeMode == ThemeMode.dark ? '切换到亮色主题' : '切换到暗色主题',
            onPressed: widget.onToggleTheme,
            icon: Icon(
              widget.themeMode == ThemeMode.dark
                  ? Icons.light_mode_outlined
                  : Icons.dark_mode_outlined,
            ),
          ),
          IconButton(
            tooltip: '重新发现 TV',
            onPressed: _discovering ? null : _discoverTvs,
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 960),
            child: ListView(
              padding: const EdgeInsets.all(16),
              children: [
                _SectionTitle(
                  title: '1. 选择 TV',
                  action: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      TextButton.icon(
                        onPressed: _addingManual ? null : _addTvManually,
                        icon: const Icon(Icons.add_link),
                        label: const Text('手动添加'),
                      ),
                      if (_discovering) ...[
                        const SizedBox(width: 8),
                        const SizedBox(
                          width: 24,
                          height: 24,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        ),
                      ],
                    ],
                  ),
                ),
                const SizedBox(height: 8),
                if (_tvs.isEmpty)
                  const Card(
                    child: ListTile(
                      leading: Icon(Icons.tv_off_outlined),
                      title: Text('尚未发现 TV'),
                      subtitle: Text('点击右上角刷新，搜索需要约 5 秒。'),
                    ),
                  )
                else
                  ..._tvs.map(
                    (tv) => Card(
                      child: ListTile(
                        onTap: () => setState(() => _selectedTv = tv),
                        title: Text(tv.name),
                        subtitle: Text(
                          '${tv.host}:${tv.port}\n证书 ${tv.fingerprint.substring(0, 12)}…',
                        ),
                        leading: const Icon(Icons.connected_tv),
                        trailing: Icon(
                          _selectedTv == tv
                              ? Icons.check_circle
                              : Icons.radio_button_unchecked,
                        ),
                      ),
                    ),
                  ),
                const SizedBox(height: 20),
                const _SectionTitle(title: '2. 设置播放任务'),
                const SizedBox(height: 8),
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      children: [
                        TextField(
                          controller: _taskNameController,
                          maxLength: 120,
                          decoration: const InputDecoration(
                            labelText: '任务名称',
                            helperText: '发布后可在 TV 端按名称查找任务',
                            prefixIcon: Icon(Icons.edit_note_outlined),
                            border: OutlineInputBorder(),
                          ),
                        ),
                        SwitchListTile.adaptive(
                          contentPadding: EdgeInsets.zero,
                          title: const Text('整体循环播放'),
                          subtitle: Text(
                            _loopPlayback ? '播放至最后一张后从头继续' : '播放至最后一张后停止',
                          ),
                          value: _loopPlayback,
                          onChanged: (value) =>
                              setState(() => _loopPlayback = value),
                        ),
                        const Divider(),
                        Row(
                          children: [
                            const Icon(Icons.timer_outlined),
                            const SizedBox(width: 12),
                            const Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text('统一播放时长'),
                                  Text(
                                    '调整后应用到全部图片',
                                    style: TextStyle(fontSize: 12),
                                  ),
                                ],
                              ),
                            ),
                            IconButton(
                              tooltip: '减少统一播放时长',
                              onPressed: _uniformDurationSeconds <= 2
                                  ? null
                                  : () => _setUniformDuration(
                                      _uniformDurationSeconds - 1,
                                    ),
                              icon: const Icon(Icons.remove_circle_outline),
                            ),
                            SizedBox(
                              width: 58,
                              child: Text(
                                '$_uniformDurationSeconds 秒',
                                textAlign: TextAlign.center,
                              ),
                            ),
                            IconButton(
                              tooltip: '增加统一播放时长',
                              onPressed: _uniformDurationSeconds >= 300
                                  ? null
                                  : () => _setUniformDuration(
                                      _uniformDurationSeconds + 1,
                                    ),
                              icon: const Icon(Icons.add_circle_outline),
                            ),
                          ],
                        ),
                        const SizedBox(height: 12),
                        DropdownButtonFormField<String>(
                          initialValue: _transitionType,
                          decoration: const InputDecoration(
                            labelText: '图片切换特效',
                            prefixIcon: Icon(Icons.animation_outlined),
                            border: OutlineInputBorder(),
                          ),
                          items: const [
                            DropdownMenuItem(value: 'NONE', child: Text('无特效')),
                            DropdownMenuItem(value: 'FADE', child: Text('淡入')),
                            DropdownMenuItem(
                              value: 'SLIDE_LEFT',
                              child: Text('从右向左滑入'),
                            ),
                            DropdownMenuItem(
                              value: 'SLIDE_RIGHT',
                              child: Text('从左向右滑入'),
                            ),
                            DropdownMenuItem(
                              value: 'KEN_BURNS',
                              child: Text('缓慢缩放'),
                            ),
                          ],
                          onChanged: (value) {
                            if (value != null) {
                              setState(() => _transitionType = value);
                            }
                          },
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 20),
                _SectionTitle(
                  title: '3. 选择图片并编排',
                  action: FilledButton.icon(
                    onPressed: _images.length >= _maxImageCount
                        ? null
                        : _pickImages,
                    icon: const Icon(Icons.add_photo_alternate_outlined),
                    label: Text('选择图片（${_images.length}/$_maxImageCount）'),
                  ),
                ),
                const SizedBox(height: 8),
                if (_images.isEmpty)
                  const Card(
                    child: Padding(
                      padding: EdgeInsets.all(24),
                      child: Center(child: Text('尚未选择图片')),
                    ),
                  )
                else
                  ReorderableListView.builder(
                    shrinkWrap: true,
                    physics: const NeverScrollableScrollPhysics(),
                    buildDefaultDragHandles: false,
                    itemCount: _images.length,
                    onReorder: (oldIndex, newIndex) {
                      setState(() {
                        if (newIndex > oldIndex) newIndex -= 1;
                        final image = _images.removeAt(oldIndex);
                        _images.insert(newIndex, image);
                      });
                    },
                    itemBuilder: (context, index) {
                      final image = _images[index];
                      return Card(
                        key: ValueKey(image.path),
                        child: Padding(
                          padding: const EdgeInsets.fromLTRB(8, 10, 8, 8),
                          child: Column(
                            children: [
                              Row(
                                children: [
                                  ReorderableDragStartListener(
                                    index: index,
                                    child: const Padding(
                                      padding: EdgeInsets.all(10),
                                      child: Icon(Icons.drag_handle),
                                    ),
                                  ),
                                  ClipRRect(
                                    borderRadius: BorderRadius.circular(6),
                                    child: Image.file(
                                      File(image.path),
                                      width: 56,
                                      height: 56,
                                      fit: BoxFit.cover,
                                      errorBuilder: (_, _, _) => const SizedBox(
                                        width: 56,
                                        height: 56,
                                        child: Icon(
                                          Icons.broken_image_outlined,
                                        ),
                                      ),
                                    ),
                                  ),
                                  const SizedBox(width: 12),
                                  Expanded(
                                    child: Column(
                                      crossAxisAlignment:
                                          CrossAxisAlignment.start,
                                      children: [
                                        Tooltip(
                                          message: image.name,
                                          child: Text(
                                            '${index + 1}. ${image.name}',
                                            maxLines: 1,
                                            overflow: TextOverflow.ellipsis,
                                          ),
                                        ),
                                        const SizedBox(height: 4),
                                        Text(
                                          _formatBytes(image.size),
                                          style: Theme.of(
                                            context,
                                          ).textTheme.bodySmall,
                                        ),
                                      ],
                                    ),
                                  ),
                                  IconButton(
                                    tooltip: '移除图片',
                                    onPressed: () =>
                                        setState(() => _images.removeAt(index)),
                                    icon: const Icon(Icons.delete_outline),
                                  ),
                                ],
                              ),
                              const Divider(height: 16),
                              Row(
                                children: [
                                  const SizedBox(width: 10),
                                  const Icon(Icons.timer_outlined, size: 20),
                                  const SizedBox(width: 8),
                                  const Text('播放间隔'),
                                  const Spacer(),
                                  IconButton(
                                    tooltip: '减少播放时长',
                                    onPressed: image.durationSeconds <= 2
                                        ? null
                                        : () => setState(
                                            () => image.durationSeconds -= 1,
                                          ),
                                    icon: const Icon(
                                      Icons.remove_circle_outline,
                                    ),
                                  ),
                                  SizedBox(
                                    width: 54,
                                    child: Text(
                                      '${image.durationSeconds} 秒',
                                      textAlign: TextAlign.center,
                                    ),
                                  ),
                                  IconButton(
                                    tooltip: '增加播放时长',
                                    onPressed: image.durationSeconds >= 300
                                        ? null
                                        : () => setState(
                                            () => image.durationSeconds += 1,
                                          ),
                                    icon: const Icon(Icons.add_circle_outline),
                                  ),
                                ],
                              ),
                            ],
                          ),
                        ),
                      );
                    },
                  ),
                const SizedBox(height: 20),
                FilledButton.icon(
                  onPressed:
                      _selectedTv == null || _images.isEmpty || _publishing
                      ? null
                      : _publish,
                  icon: _publishing
                      ? const SizedBox(
                          width: 20,
                          height: 20,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.cloud_upload_outlined),
                  label: Text(_publishing ? '正在发布…' : '4. 发布并开始播放'),
                ),
                const SizedBox(height: 12),
                Semantics(
                  liveRegion: true,
                  child: Text(_status, textAlign: TextAlign.center),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle({required this.title, this.action});

  final String title;
  final Widget? action;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Expanded(
          child: Text(title, style: Theme.of(context).textTheme.titleLarge),
        ),
        ?action,
      ],
    );
  }
}

class _DiscoveredTv {
  const _DiscoveredTv({
    required this.deviceId,
    required this.name,
    required this.host,
    required this.port,
    required this.fingerprint,
  });

  factory _DiscoveredTv.fromPlatform(Map<dynamic, dynamic> value) {
    return _DiscoveredTv(
      deviceId: value['deviceId'] as String? ?? '',
      name: value['name'] as String? ?? 'Swiper TV',
      host: value['host'] as String? ?? '',
      port: value['port'] as int? ?? 39821,
      fingerprint: value['fingerprint'] as String? ?? '',
    );
  }

  final String deviceId;
  final String name;
  final String host;
  final int port;
  final String fingerprint;

  @override
  bool operator ==(Object other) =>
      other is _DiscoveredTv && other.deviceId == deviceId;

  @override
  int get hashCode => deviceId.hashCode;
}

class _SelectedImage {
  _SelectedImage({required this.path, required this.name, required this.size});

  factory _SelectedImage.fromPlatform(Map<dynamic, dynamic> value) {
    return _SelectedImage(
      path: value['path'] as String? ?? '',
      name: value['name'] as String? ?? 'image',
      size: value['size'] as int? ?? 0,
    );
  }

  final String path;
  final String name;
  final int size;
  int durationSeconds = 10;
}

final class _ManualEndpoint {
  const _ManualEndpoint(this.host, this.port);

  final String host;
  final int port;
}

String _formatBytes(int bytes) {
  if (bytes >= 1024 * 1024) {
    return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MiB';
  }
  if (bytes >= 1024) return '${(bytes / 1024).toStringAsFixed(1)} KiB';
  return '$bytes B';
}

String _defaultTaskName(DateTime dateTime) {
  String twoDigits(int value) => value.toString().padLeft(2, '0');
  return '播放任务 ${dateTime.year}-${twoDigits(dateTime.month)}-'
      '${twoDigits(dateTime.day)} ${twoDigits(dateTime.hour)}:'
      '${twoDigits(dateTime.minute)}';
}
