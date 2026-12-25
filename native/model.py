"""Makes style.bin, the two models that style.rs and mood.rs run. Their licences are in style-licence.txt next to it.

The first is mn04_as from EfficientAT by Florian Schmid and others: https://github.com/fschmid56/EfficientAT. Get that
repository and mn04_as_mAP_432.pt from its releases.
The second is MusiCNN by Jordi Pons (the one called MSD_musicnn): https://github.com/jordipons/musicnn. Get it as
musicnn_embedding.onnx from https://github.com/NeptuneHub/AudioMuse-AI, which turned it into that format.
Needs PyTorch and onnx. Use: python model.py <EfficientAT folder> <mn04_as_mAP_432.pt> <musicnn_embedding.onnx> <style.bin>
"""
import os
import struct
import sys

import numpy as np
import onnx
import torch
from torch import nn

folder, weights, second, target = map(os.path.abspath, sys.argv[1:])
sys.path.insert(0, folder)
# It reads files from there.
os.chdir(folder)
from models.mn.block_types import InvertedResidual  # noqa: E402
from models.mn.model import get_model  # noqa: E402

model = get_model(width_mult=0.4)
model.load_state_dict(torch.load(weights, map_location='cpu', weights_only=True))
model.eval()
out = [b'CRS2']


def numbers(tensor):
    out.append(tensor.detach().numpy().astype('<f2').tobytes())


def conv(layer, norm):
    # What the normalisation does can be done by the weights before it.
    scale = norm.weight / torch.sqrt(norm.running_var + norm.eps)
    out.append(struct.pack('<B5H', 1, layer.in_channels, layer.out_channels, layer.kernel_size[0], layer.stride[0], layer.groups))
    numbers(layer.weight * scale[:, None, None, None])
    numbers(norm.bias - norm.running_mean * scale)


def activation(layer):
    out.append(bytes([{nn.ReLU: 2, nn.Hardswish: 3}[type(layer)]]))


def attention(layer):
    one, = layer.conc_se_layers
    out.append(struct.pack('<B2H', 4, one.fc1.in_features, one.fc1.out_features))
    for part in (one.fc1, one.fc2):
        numbers(part.weight)
        numbers(part.bias)


def walk(layers):
    for layer in layers:
        if isinstance(layer, InvertedResidual):
            if layer.use_res_connect:
                out.append(bytes([5]))
            walk(layer.block)
            if layer.use_res_connect:
                out.append(bytes([6]))
        elif isinstance(layer, nn.Sequential):
            parts = list(layer)
            conv(parts[0], parts[1])
            if len(parts) > 2:
                activation(parts[2])
        else:
            attention(layer)


walk(model.features)
out.append(bytes([0]))

net = onnx.load(second).graph
known = {it.name: onnx.numpy_helper.to_array(it) for it in net.initializer}
norms = [node for node in net.node if node.op_type == 'BatchNormalization']
after = {node.input[0]: node for node in net.node if node.op_type in ('Relu', 'BatchNormalization')}


def norm_of(node):
    scale, bias, mean, variance = (known[name] for name in node.input[1:])
    scale = scale / np.sqrt(variance + node.attribute[0].f)
    return scale, bias - mean * scale


out.append(struct.pack('<2f', *(it.item() for it in norm_of(norms[0]))))
# In the order that mood.rs has them.
order = ['conv2d', 'conv2d_1', 'conv2d_2', 'conv2d_3', 'conv2d_4', 'conv2d_5', 'conv2d_6', 'conv2d_7']
convs = {node.input[1].split('/')[0]: node for node in net.node if node.op_type == 'Conv'}
for name in order:
    conv = convs[name]
    # Filters, bands, moments.
    numbers(torch.from_numpy(known[conv.input[1]][:, 0].transpose(0, 2, 1).copy()))
    numbers(torch.from_numpy(known[conv.input[2]].copy()))
    for part in norm_of(after[after[conv.output[0]].output[0]]):
        numbers(torch.from_numpy(part.copy()))
scale, shift, dense, bias = (next(value for name, value in known.items() if name.endswith(end)) for end in (
    'batch_normalization_9/batchnorm/mul:0', 'batch_normalization_9/batchnorm/sub:0', 'dense/kernel/read:0', 'dense/bias/read:0'))
weights = (dense * scale[:, None]).T
# There the highest and the average take turns.
numbers(torch.from_numpy(np.concatenate([weights[:, ::2], weights[:, 1::2]], 1)))
numbers(torch.from_numpy(bias + shift @ dense))

with open(target, 'wb') as file:
    file.write(b''.join(out))
