#include "flutter_window.h"

#include <shobjidl.h>

#include <cstdint>
#include <optional>
#include <string>

#include "flutter/generated_plugin_registrant.h"
#include "utils.h"

namespace {

flutter::EncodableList PickImages(HWND owner) {
  IFileOpenDialog* dialog = nullptr;
  HRESULT result = CoCreateInstance(CLSID_FileOpenDialog, nullptr,
                                    CLSCTX_INPROC_SERVER,
                                    IID_PPV_ARGS(&dialog));
  if (FAILED(result) || dialog == nullptr) {
    return {};
  }

  DWORD options = 0;
  dialog->GetOptions(&options);
  dialog->SetOptions(options | FOS_ALLOWMULTISELECT | FOS_FILEMUSTEXIST |
                     FOS_FORCEFILESYSTEM);
  const COMDLG_FILTERSPEC filters[] = {
      {L"Supported images", L"*.jpg;*.jpeg;*.png;*.webp"},
  };
  dialog->SetFileTypes(1, filters);
  dialog->SetTitle(L"Select images to publish to TV");

  result = dialog->Show(owner);
  if (FAILED(result)) {
    dialog->Release();
    return {};
  }

  IShellItemArray* selected_items = nullptr;
  result = dialog->GetResults(&selected_items);
  dialog->Release();
  if (FAILED(result) || selected_items == nullptr) {
    return {};
  }

  DWORD count = 0;
  selected_items->GetCount(&count);
  flutter::EncodableList files;
  for (DWORD index = 0; index < count; ++index) {
    IShellItem* item = nullptr;
    if (FAILED(selected_items->GetItemAt(index, &item)) || item == nullptr) {
      continue;
    }
    PWSTR path_chars = nullptr;
    if (SUCCEEDED(item->GetDisplayName(SIGDN_FILESYSPATH, &path_chars)) &&
        path_chars != nullptr) {
      const std::wstring path(path_chars);
      const size_t separator = path.find_last_of(L"\\/");
      const std::wstring name = separator == std::wstring::npos
                                    ? path
                                    : path.substr(separator + 1);
      WIN32_FILE_ATTRIBUTE_DATA attributes = {};
      int64_t size = 0;
      if (GetFileAttributesExW(path.c_str(), GetFileExInfoStandard,
                               &attributes)) {
        ULARGE_INTEGER value;
        value.HighPart = attributes.nFileSizeHigh;
        value.LowPart = attributes.nFileSizeLow;
        size = static_cast<int64_t>(value.QuadPart);
      }
      files.emplace_back(flutter::EncodableMap{
          {flutter::EncodableValue("path"),
           flutter::EncodableValue(Utf8FromUtf16(path.c_str()))},
          {flutter::EncodableValue("name"),
           flutter::EncodableValue(Utf8FromUtf16(name.c_str()))},
          {flutter::EncodableValue("size"), flutter::EncodableValue(size)},
      });
      CoTaskMemFree(path_chars);
    }
    item->Release();
  }
  selected_items->Release();
  return files;
}

}  // namespace

FlutterWindow::FlutterWindow(const flutter::DartProject& project)
    : project_(project) {}

FlutterWindow::~FlutterWindow() {}

bool FlutterWindow::OnCreate() {
  if (!Win32Window::OnCreate()) {
    return false;
  }

  RECT frame = GetClientArea();

  // The size here must match the window dimensions to avoid unnecessary surface
  // creation / destruction in the startup path.
  flutter_controller_ = std::make_unique<flutter::FlutterViewController>(
      frame.right - frame.left, frame.bottom - frame.top, project_);
  // Ensure that basic setup of the controller was successful.
  if (!flutter_controller_->engine() || !flutter_controller_->view()) {
    return false;
  }
  RegisterPlugins(flutter_controller_->engine());
  platform_channel_ =
      std::make_unique<flutter::MethodChannel<flutter::EncodableValue>>(
          flutter_controller_->engine()->messenger(),
          "com.swiperapp.controller/platform",
          &flutter::StandardMethodCodec::GetInstance());
  platform_channel_->SetMethodCallHandler(
      [this](const flutter::MethodCall<flutter::EncodableValue>& call,
             std::unique_ptr<flutter::MethodResult<flutter::EncodableValue>>
                 result) {
        if (call.method_name() == "pickImages") {
          result->Success(flutter::EncodableValue(PickImages(GetHandle())));
          return;
        }
        result->NotImplemented();
      });
  SetChildContent(flutter_controller_->view()->GetNativeWindow());

  flutter_controller_->engine()->SetNextFrameCallback([&]() {
    this->Show();
  });

  // Flutter can complete the first frame before the "show window" callback is
  // registered. The following call ensures a frame is pending to ensure the
  // window is shown. It is a no-op if the first frame hasn't completed yet.
  flutter_controller_->ForceRedraw();

  return true;
}

void FlutterWindow::OnDestroy() {
  if (flutter_controller_) {
    platform_channel_.reset();
    flutter_controller_ = nullptr;
  }

  Win32Window::OnDestroy();
}

LRESULT
FlutterWindow::MessageHandler(HWND hwnd, UINT const message,
                              WPARAM const wparam,
                              LPARAM const lparam) noexcept {
  // Give Flutter, including plugins, an opportunity to handle window messages.
  if (flutter_controller_) {
    std::optional<LRESULT> result =
        flutter_controller_->HandleTopLevelWindowProc(hwnd, message, wparam,
                                                      lparam);
    if (result) {
      return *result;
    }
  }

  switch (message) {
    case WM_FONTCHANGE:
      flutter_controller_->engine()->ReloadSystemFonts();
      break;
  }

  return Win32Window::MessageHandler(hwnd, message, wparam, lparam);
}
