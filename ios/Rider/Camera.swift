import SwiftUI
import AVFoundation
import PhotosUI

extension View {
    /// Opens the camera over this view, or says how to allow it. Opens the photos instead when asked to, or when there is no camera, as on some simulators.
    func camera(_ on: Binding<Bool>,library: Bool = false,front: Bool = false,took: @escaping (Data) -> Void) -> some View {
        modifier(Shoot(on:on,library:library,front:front,took:took))
    }
}
private struct Shoot: ViewModifier {
    @Binding var on: Bool
    let library, front: Bool
    let took: (Data) -> Void
    @State private var pick: PhotosPickerItem?
    @Environment(\.openURL) private var open
    func body(content: Content) -> some View {
        let roll = library || !Camera.here, no = !roll && [.denied,.restricted].contains(AVCaptureDevice.authorizationStatus(for:.video))
        content
            .fullScreenCover(isPresented:Binding(get:{ on && !roll && !no },set:{ on = $0 })) { Camera(front:front,took:took).background(.black).ignoresSafeArea() }
            .photosPicker(isPresented:Binding(get:{ on && roll },set:{ on = $0 }),selection:$pick,matching:.images)
            .task(id:pick) {
                guard let chosen = pick else { return }
                // One that can't be read is sent on empty, so the page says so.
                took((try? await chosen.loadTransferable(type:Data.self)) ?? Data())
                pick = nil
            }
            .alert("Foodify can’t use the camera",isPresented:Binding(get:{ on && no },set:{ on = $0 })) {
                Button("Open Settings") { open(URL(string:UIApplication.openSettingsURLString)!) }
                Button("Cancel",role:.cancel) {}
            } message: { Text("Turn on Camera for Foodify Rider in Settings.") }
    }
}
/// The phone's own camera.
struct Camera: UIViewControllerRepresentable {
    let front: Bool
    let took: (Data) -> Void
    @Environment(\.dismiss) private var dismiss
    static var here: Bool { UIImagePickerController.isSourceTypeAvailable(.camera) }
    func makeCoordinator() -> Roll { Roll() }
    func makeUIViewController(context: Context) -> UIImagePickerController {
        let view = UIImagePickerController()
        view.sourceType = .camera
        if front && UIImagePickerController.isCameraDeviceAvailable(.front) { view.cameraDevice = .front }
        view.delegate = context.coordinator
        return view
    }
    func updateUIViewController(_ view: UIImagePickerController,context: Context) {
        context.coordinator.done = { photo in
            if let data = photo?.jpegData(compressionQuality:0.9) { took(data) }
            dismiss()
        }
    }
    final class Roll: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        var done: (UIImage?) -> Void = { _ in }
        func imagePickerController(_ view: UIImagePickerController,didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey:Any]) { done(info[.originalImage] as? UIImage) }
        func imagePickerControllerDidCancel(_ view: UIImagePickerController) { done(nil) }
    }
}
