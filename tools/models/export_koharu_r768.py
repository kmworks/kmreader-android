"""Export Koharu Layout HighRes as an r768 detection-only ONNX graph.

Pinned source weights: mayocream/koharu-layout-highres at
68077eb09401a46e548190ff2786bd405113ea8b (Apache-2.0 + Manga109 NOTICE).
Requires the RF-DETR 1.7.0 source, torch 2.15.x (2.16 removes torch.jit.script),
onnx, onnxscript, safetensors and onnxruntime. Example:

  python tools/models/export_koharu_r768.py model.safetensors koharu-r768-fp32.onnx
  python tools/models/export_koharu_r768.py model.safetensors koharu-r768-int8.onnx --quantize

The graph consumes RGB ImageNet-normalized NCHW [1,3,768,768] and emits logits
[1,300,5] plus normalized cxcywh boxes [1,300,4]. The mask head is deliberately
excluded because manga translation only consumes text boxes.
"""

import argparse
import onnx
import torch
from onnxscript import opset23 as op
from rfdetr import RFDETRSeg2XLarge
from safetensors.torch import load_file

RESOLUTION = 768
SOURCE_RESOLUTION = 1920


class DetectionNetwork(torch.nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model

    def forward(self, pixel_values):
        model = self.model
        srcs, _, positions, cross_attn_srcs = model.backbone(pixel_values)
        hs, ref_unsigmoid, _, _ = model.transformer(
            srcs,
            None,
            positions,
            model.refpoint_embed.weight[: model.num_queries],
            model.query_feat.weight[: model.num_queries],
            cross_attn_srcs=cross_attn_srcs,
        )[:4]
        delta = model.bbox_embed(hs)
        boxes = torch.concat(
            [
                delta[..., :2] * ref_unsigmoid[..., 2:] + ref_unsigmoid[..., :2],
                delta[..., 2:].exp() * ref_unsigmoid[..., 2:],
            ],
            dim=-1,
        )
        return model.class_embed(hs), boxes


def attention(query, key, value, attn_mask=None, dropout_p=0.0, is_causal=False, scale=None, enable_gqa=False):
    assert attn_mask is None and not is_causal and dropout_p == 0.0 and scale is None and not enable_gqa
    outputs = op.Attention(query, key, value)
    return outputs[0] if isinstance(outputs, (tuple, list)) else outputs


def build(weights):
    # Load in the checkpoint's native grid. RF-DETR's embeddings forward interpolates the original
    # 160x160 positions to the 64x64 r768 input during export; constructing at r768 before loading
    # would incorrectly reject the native 25,601-position parameter.
    wrapper = RFDETRSeg2XLarge(
        pretrain_weights=None,
        resolution=SOURCE_RESOLUTION,
        positional_encoding_size=SOURCE_RESOLUTION // 12,
        num_classes=4,
        device="cpu",
    )
    model = wrapper.model.model
    result = model.load_state_dict(load_file(weights), strict=False)
    assert result.unexpected_keys == [] and result.missing_keys == ["_kp_active_mask"], result
    for module in model.modules():
        if hasattr(module, "set_attn_implementation"):
            module.set_attn_implementation("sdpa")
    model.export()
    return model.eval()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("weights")
    parser.add_argument("output")
    parser.add_argument("--quantize", action="store_true", help="dynamic INT8 weight quantization")
    args = parser.parse_args()

    torch.set_grad_enabled(False)
    model = DetectionNetwork(build(args.weights)).eval()
    pixels = torch.randn(1, 3, RESOLUTION, RESOLUTION)
    torch.onnx.export(
        model,
        (pixels,),
        args.output,
        input_names=["pixel_values"],
        output_names=["logits", "boxes"],
        opset_version=23,
        dynamo=True,
        external_data=False,
        optimize=True,
        custom_translation_table={torch.ops.aten.scaled_dot_product_attention.default: attention},
    )
    graph = onnx.load(args.output)
    graph.doc_string = "Koharu Layout HighRes r768 detection-only; source revision 68077eb"
    for node in graph.graph.node:
        del node.metadata_props[:]
    onnx.save(graph, args.output)

    if args.quantize:
        from onnxruntime.quantization import QuantType, quantize_dynamic

        quantize_dynamic(
            args.output,
            args.output,
            weight_type=QuantType.QInt8,
            op_types_to_quantize=["MatMul", "Gemm", "Conv"],
        )
    print(args.output)


if __name__ == "__main__":
    main()
