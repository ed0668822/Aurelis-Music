// SPDX-License-Identifier: LGPL-3.0-or-later
#include <onnxruntime_cxx_api.h>

#include <algorithm>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>

namespace fs = std::filesystem;

std::vector<std::string> split(const std::string& text, char separator) {
    std::istringstream stream(text);
    std::vector<std::string> fields;
    for (std::string field; std::getline(stream, field, separator);) {
        fields.push_back(field);
    }
    return fields;
}

template<class T>
std::vector<T> read_tensor(const fs::path& file, size_t count) {
    std::ifstream input(file, std::ios::binary);
    std::vector<T> values(count);
    input.read(reinterpret_cast<char*>(values.data()), count * sizeof(T));
    if (!input || input.peek() != std::char_traits<char>::eof()) {
        throw std::runtime_error("Wrong tensor size: " + file.string());
    }
    return values;
}

struct Fixture {
    std::string name;
    std::vector<int64_t> shape;
    std::vector<float> floating;
    std::vector<int64_t> integer;
};

int verify(const fs::path& model, const fs::path& fixtures) {
    std::ifstream table(fixtures / "tensors.tsv");
    if (!table) throw std::runtime_error("Missing tensor index");
    std::vector<Fixture> inputs, outputs;
    for (std::string line; std::getline(table, line);) {
        const auto fields = split(line, '\t');
        if (fields.size() != 5) throw std::runtime_error("Invalid tensor index");
        Fixture fixture;
        fixture.name = fields[1];
        size_t count = 1;
        for (const auto& dim : split(fields[3], ',')) {
            const auto value = std::stoll(dim);
            if (value <= 0 || value > 50000000 || count > 50000000 / static_cast<size_t>(value)) {
                throw std::runtime_error("Invalid tensor shape");
            }
            fixture.shape.push_back(value);
            count *= value;
        }
        if (fields[2] == "<i8") fixture.integer = read_tensor<int64_t>(fixtures / fields[4], count);
        else if (fields[2] == "<f4") fixture.floating = read_tensor<float>(fixtures / fields[4], count);
        else throw std::runtime_error("Unsupported tensor type");
        (fields[0] == "input" ? inputs : outputs).push_back(std::move(fixture));
    }

    Ort::Env environment(ORT_LOGGING_LEVEL_ERROR, "fusion-android-probe");
    Ort::SessionOptions options;
    options.SetExecutionMode(ORT_SEQUENTIAL);
    options.SetIntraOpNumThreads(1);
    options.SetInterOpNumThreads(1);
    options.DisableCpuMemArena();
    options.DisableMemPattern();
    Ort::Session session(environment, model.c_str(), options);
    auto cpu = Ort::MemoryInfo::CreateCpu(OrtArenaAllocator, OrtMemTypeDefault);

    std::vector<const char*> input_names, output_names;
    std::vector<Ort::Value> tensors;
    for (auto& fixture : inputs) {
        input_names.push_back(fixture.name.c_str());
        if (fixture.integer.empty()) {
            tensors.push_back(Ort::Value::CreateTensor<float>(
                cpu, fixture.floating.data(), fixture.floating.size(), fixture.shape.data(), fixture.shape.size()));
        } else {
            tensors.push_back(Ort::Value::CreateTensor<int64_t>(
                cpu, fixture.integer.data(), fixture.integer.size(), fixture.shape.data(), fixture.shape.size()));
        }
    }
    for (const auto& fixture : outputs) output_names.push_back(fixture.name.c_str());
    const auto results = session.Run(Ort::RunOptions{}, input_names.data(), tensors.data(), tensors.size(),
                                     output_names.data(), output_names.size());
    double max_error = 0.0;
    for (size_t i = 0; i < results.size(); ++i) {
        const auto& expected = outputs[i];
        const auto info = results[i].GetTensorTypeAndShapeInfo();
        if (info.GetShape() != expected.shape) throw std::runtime_error("ONNX tensor shape changed");
        const float* observed = results[i].GetTensorData<float>();
        for (size_t j = 0; j < expected.floating.size(); ++j) {
            const double error = std::abs(double(observed[j]) - expected.floating[j]);
            max_error = std::max(max_error, error);
            if (!std::isfinite(observed[j]) || error > 0.0005 + 0.003 * std::abs(expected.floating[j])) {
                throw std::runtime_error("FP32 parity failed: " + expected.name);
            }
        }
    }
    std::cout << model.filename() << " max_absolute_error=" << max_error << '\n';
    return 0;
}

int main(int argc, char** argv) {
    try {
        if (argc != 3) throw std::runtime_error("Usage: probe MODEL.onnx FIXTURE_DIRECTORY");
        return verify(argv[1], argv[2]);
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
