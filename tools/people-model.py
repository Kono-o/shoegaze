"""Turns MediaPipe's selfie segmenter (Apache 2.0) into the small file People.kt runs.

  python tools/people-model.py selfie_segmenter.tflite app/src/main/assets/people.bin

Layout: int32 length of the plan, the plan as text (one step per line), then every weight as a float16.
Needs: pip install tflite numpy
"""
import struct, sys
import numpy as np, tflite

raw = open(sys.argv[1], 'rb').read()
model = tflite.Model.GetRootAsModel(raw, 0); graph = model.Subgraphs(0)
names = {v: k for k, v in vars(tflite.BuiltinOperator).items() if isinstance(v, int)}
data, plan, weights = {}, [], []
start = 0

def tensor(i):
    t = graph.Tensors(i); b = model.Buffers(t.Buffer())
    return b.DataAsNumpy().tobytes() if b.DataLength() else b'', [int(x) for x in t.ShapeAsNumpy()], t.Type()

def keep(i):
    """Adds a constant to the weights and says where it went."""
    global start
    a = data[i]; at = start; weights.append(a.ravel()); start += a.size
    return at

def options(op, kind):
    o = kind(); o.Init(op.BuiltinOptions().Bytes, op.BuiltinOptions().Pos); return o

for n in range(graph.OperatorsLength()):
    op = graph.Operators(n); code = model.OperatorCodes(op.OpcodeIndex())
    name = names[max(code.BuiltinCode(), code.DeprecatedBuiltinCode())]
    i, out = [int(x) for x in op.InputsAsNumpy()], int(op.OutputsAsNumpy()[0])
    if name == 'DEQUANTIZE':
        b, shape, kind = tensor(i[0]); assert kind == tflite.TensorType.FLOAT16
        data[out] = np.frombuffer(b, np.float16).reshape(shape)
    elif name in ('CONV_2D', 'DEPTHWISE_CONV_2D'):
        deep = name[0] == 'D'; o = options(op, tflite.DepthwiseConv2DOptions if deep else tflite.Conv2DOptions)
        assert o.Padding() == tflite.Padding.SAME or data[i[1]].shape[1] == 1, name
        assert o.FusedActivationFunction() == 0 and o.DilationHFactor() == 1
        s = data[i[1]].shape
        plan.append(f"{'deep' if deep else 'conv'} {i[0]} {out} {s[1]} {o.StrideH()} {s[3] if deep else s[0]} {keep(i[1])} {keep(i[2])}")
    elif name == 'AVERAGE_POOL_2D':
        o = options(op, tflite.Pool2DOptions); shape = tensor(i[0])[1]
        assert (o.FilterHeight(), o.FilterWidth()) == tuple(shape[1:3])
        plan.append(f"mean {i[0]} {out}")
    elif name == 'RESIZE_BILINEAR':
        o = options(op, tflite.ResizeBilinearOptions); shape = tensor(out)[1]
        assert not o.AlignCorners()
        plan.append(f"grow {i[0]} {out} {shape[1]} {int(o.HalfPixelCenters())}")
    elif name in ('ADD', 'MUL'): plan.append(f"{name.lower()} {i[0]} {i[1]} {out}")
    elif name in ('RELU', 'HARD_SWISH', 'LOGISTIC'): plan.append(f"{dict(RELU='relu', HARD_SWISH='swish', LOGISTIC='sigmoid')[name]} {i[0]} {out}")
    elif name == 'CUSTOM': plan.append(f"up {i[0]} {out} {keep(i[1])} {keep(i[2])}"); assert data[i[1]].shape[1:3] == (2, 2)
    else: raise SystemExit(f'No idea what to do with {name}')

text = '\n'.join(plan).encode()
with open(sys.argv[2], 'wb') as f:
    f.write(struct.pack('<i', len(text))); f.write(text); f.write(np.concatenate(weights).astype('<f2').tobytes())
print(len(plan), 'steps,', start, 'weights')
